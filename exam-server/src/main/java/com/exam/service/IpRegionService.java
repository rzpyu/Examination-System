package com.exam.service;

import com.exam.security.ClientIpResolver;
import lombok.Value;
import org.lionsoul.ip2region.service.Config;
import org.lionsoul.ip2region.service.Ip2Region;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.web.util.matcher.IpAddressMatcher;
import org.springframework.stereotype.Service;

import javax.annotation.PreDestroy;
import java.io.InputStream;
import java.util.*;
import java.util.stream.Collectors;

/** Read-only enrichment of the observed IP. No DNS, HTTP lookup or historical audit changes. */
@Service
@lombok.extern.slf4j.Slf4j
public class IpRegionService {
    private final Ip2Region database;
    private final List<IpAddressMatcher> clusterCidrs;
    private final java.util.concurrent.atomic.AtomicBoolean lookupFailureLogged = new java.util.concurrent.atomic.AtomicBoolean();
    private static final String PRIVATE_NOTE = "私有地址无法通过公网 IP 库确定省市，不能据此判断使用者的实际地区。";
    private static final List<IpAddressMatcher> PRIVATE = matchers("10.0.0.0/8,172.16.0.0/12,192.168.0.0/16,fc00::/7");
    private static final List<IpAddressMatcher> SPECIAL = matchers("0.0.0.0/8,192.0.0.0/24,192.0.2.0/24,192.88.99.0/24,198.18.0.0/15,198.51.100.0/24,203.0.113.0/24,224.0.0.0/4,240.0.0.0/4,2001:db8::/32,2001:2::/48,ff00::/8");

    @Autowired
    public IpRegionService(@org.springframework.beans.factory.annotation.Value("${exam.region-cluster-cidrs:10.244.0.0/16}") String cidrs) throws Exception {
        clusterCidrs = matchers(cidrs);
        // Full-memory searches are concurrency safe; both databases are loaded once per process.
        try (InputStream v4 = new ClassPathResource("ip-region/ip2region_v4.xdb").getInputStream();
             InputStream v6 = new ClassPathResource("ip-region/ip2region_v6.xdb").getInputStream()) {
            database = Ip2Region.create(Config.custom().setCachePolicy(Config.BufferCache).setXdbInputStream(v4).asV4(),
                    Config.custom().setCachePolicy(Config.BufferCache).setXdbInputStream(v6).asV6());
        }
    }

    private static List<IpAddressMatcher> matchers(String cidrs) {
        return Arrays.stream(cidrs.split(",")).map(String::trim).filter(s -> !s.isEmpty()).map(IpAddressMatcher::new).collect(Collectors.toList());
    }
    private static boolean in(String ip, List<IpAddressMatcher> ranges) { return ranges.stream().anyMatch(m -> m.matches(ip)); }
    private static boolean in(String ip, String range) { return new IpAddressMatcher(range).matches(ip); }
    private static Region local(String name, String type, String note) { return new Region(name, type, note, null); }

    public Region resolve(String value) {
        if (value == null || value.trim().isEmpty()) return local("未记录", "MISSING", "该日志没有来源 IP，无法查询所属地区。");
        String ip = ClientIpResolver.literal(value);
        if (ip == null) return local("无效 IP", "INVALID", "来源 IP 格式无效，未进行地区查询。");
        if (in(ip, "127.0.0.0/8") || ip.equals("0:0:0:0:0:0:0:1")) return local("本机回环", "LOOPBACK", "本机回环地址，无法定位实际地区。");
        if (in(ip, clusterCidrs)) return local("集群代理内网", "PROXY", "记录的是集群内部地址，可能来自入口代理或网络地址转换，无法确定终端地区。");
        if (in(ip, PRIVATE)) return local("局域网", "PRIVATE", PRIVATE_NOTE);
        if (in(ip, "169.254.0.0/16") || in(ip, "fe80::/10")) return local("链路本地地址", "LINK_LOCAL", PRIVATE_NOTE);
        if (in(ip, "100.64.0.0/10")) return local("运营商共享地址", "SHARED", "运营商共享地址，无法可靠确定终端地区。");
        if (in(ip, SPECIAL) || (ip.contains(":") && !in(ip, "2000::/3"))) return local("特殊用途地址", "SPECIAL", "保留、文档示例或特殊用途地址，不作地理定位。");
        try {
            return publicRegion(database.search(ip));
        } catch (Exception e) {
            if (lookupFailureLogged.compareAndSet(false, true)) log.warn("Offline IP-region lookup failed", e);
            // A lookup problem must not make the audit page unavailable.
            return local("地区暂不可用", "UNAVAILABLE", "离线 IP 库查询失败，请检查服务日志与数据库文件。");
        }
    }

    static Region publicRegion(String raw) {
        if (raw == null || raw.trim().isEmpty()) return local("未知地区", "UNKNOWN", "离线 IP 库暂无该地址的地区信息。");
        String[] parts = raw.split("\\|", -1);
        List<String> location = new ArrayList<>();
        for (int i = 0; i < Math.min(3, parts.length); i++) {
            String part = parts[i].trim();
            if (!part.isEmpty() && !part.equals("0") && !location.contains(part)) location.add(part);
        }
        if (location.isEmpty()) return local("未知地区", "UNKNOWN", "离线 IP 库暂无该地址的地区信息。");
        String isp = parts.length > 3 && !parts[3].trim().isEmpty() && !parts[3].equals("0") ? parts[3].trim() : null;
        return new Region(String.join(" / ", location), "PUBLIC", "来自 ip2region 离线库（2026-11-23 获取），表示网络地址归属地区，仅供参考，不代表使用者的精确位置。", isp);
    }

    @PreDestroy public void close() throws InterruptedException { database.close(); }

    @Value
    public static class Region { String name; String type; String note; String isp; }
}
