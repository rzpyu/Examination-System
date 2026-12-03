package com.exam.service;

import org.junit.jupiter.api.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class IpRegionServiceTest {
    static IpRegionService service;
    @BeforeAll static void open() throws Exception { service = new IpRegionService("10.244.0.0/16"); }
    @AfterAll static void close() throws InterruptedException { service.close(); }
    @Test void missingIpAndInvalidInputNeverInventARegion() {
        for (String ip : new String[]{null,""," "}) assertEquals("MISSING",service.resolve(ip).getType());
        for (String ip : new String[]{"localhost","example.com","1.2.3.4, 8.8.8.8","999.1.1.1","::1%eth0"}) assertEquals("INVALID",service.resolve(ip).getType());
    }
    @Test void privateAddressesHaveNoGeographicClaim() {
        for (String ip : new String[]{"10.0.1.1","172.16.2.1","172.31.255.254","192.168.1.126","fd01::3","::ffff:192.168.1.126"}) {
            IpRegionService.Region r=service.resolve(ip);assertEquals("PRIVATE",r.getType(),ip);assertEquals("局域网",r.getName());assertNull(r.getIsp());
        }
    }
    @Test void proxyAndSpecialAddressTypesRemainDistinct() {
        assertEquals("PROXY",service.resolve("10.244.235.192").getType());
        for(String ip:new String[]{"127.0.0.1","::1"}) assertEquals("LOOPBACK",service.resolve(ip).getType());
        for(String ip:new String[]{"169.254.1.1","fe80::8"}) assertEquals("LINK_LOCAL",service.resolve(ip).getType());
        assertEquals("SHARED",service.resolve("100.64.1.1").getType());
        for(String ip:new String[]{"0.0.0.0","192.0.2.5","198.51.100.8","203.0.113.8","198.18.1.1","224.0.0.1","255.255.255.255","2001:db8::4","ff02::1","::"}) assertEquals("SPECIAL",service.resolve(ip).getType(),ip);
    }
    @Test void realOfflineIpv4DatabaseReturnsCityAndIsp() {
        IpRegionService.Region r=service.resolve("113.92.157.29");assertEquals("PUBLIC",r.getType());assertTrue(r.getName().contains("广东省"),r.toString());assertTrue(r.getName().contains("深圳市"));assertEquals("电信",r.getIsp());
    }
    @Test void realOfflineIpv6DatabaseReturnsCityAndIsp() {
        IpRegionService.Region r=service.resolve("240e:3b7:3272:d8d0:db09:c067:8d59:539e");assertEquals("PUBLIC",r.getType());assertTrue(r.getName().contains("深圳市"),r.toString());assertEquals("电信",r.getIsp());
    }
    @Test void publicResultsKeepOnlyKnownFieldsAndRemoveDuplicates() {
        assertEquals("未知地区",IpRegionService.publicRegion("0|0|0|0|0").getName());
        assertEquals("UNKNOWN",IpRegionService.publicRegion(null).getType());
        assertEquals("中国 / 香港",IpRegionService.publicRegion("中国|香港|香港|0|CN").getName());
        assertNull(IpRegionService.publicRegion("中国|0|0|0|CN").getIsp());
    }
    @Test void sharedMemorySearcherIsSafeForConcurrentIpv4AndIpv6Lookups() throws Exception {
        ExecutorService pool=Executors.newFixedThreadPool(12);
        try {
            List<Callable<String>> tasks=new ArrayList<>();
            for(int i=0;i<300;i++){final String ip=i%2==0?"113.92.157.29":"240e:3b7:3272:d8d0:db09:c067:8d59:539e";tasks.add(()->service.resolve(ip).getName());}
            for(Future<String> f:pool.invokeAll(tasks)) assertTrue(f.get(10,TimeUnit.SECONDS).contains("深圳市"));
        } finally {pool.shutdownNow();}
    }
}
