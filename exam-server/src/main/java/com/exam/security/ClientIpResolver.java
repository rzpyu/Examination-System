package com.exam.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.web.util.matcher.IpAddressMatcher;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import javax.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.util.*;
import java.util.stream.Collectors;

/** Trust only the immediate allowlisted proxy, which must overwrite X-Real-IP. Never parse XFF. */
@Component
public class ClientIpResolver {
    private final List<IpAddressMatcher> trusted;
    public ClientIpResolver(@Value("${exam.trusted-proxy-cidrs:10.244.0.0/16}") String cidrs){
        trusted=Arrays.stream(cidrs.split(",")).map(String::trim).filter(s->!s.isEmpty()).map(IpAddressMatcher::new).collect(Collectors.toList());
    }
    public String current(){
        Object attributes=RequestContextHolder.getRequestAttributes();
        return attributes instanceof ServletRequestAttributes?resolve(((ServletRequestAttributes)attributes).getRequest()):null;
    }
    public String resolve(HttpServletRequest request){
        String peer=literal(request.getRemoteAddr());
        if(peer==null)return null;
        if(trusted.stream().anyMatch(m->m.matches(peer))){
            List<String> values=Collections.list(request.getHeaders("X-Real-IP"));
            if(values.size()==1){String ip=literal(values.get(0));if(ip!=null)return ip;}
        }
        return peer;
    }
    public static String literal(String value){
        if(value==null)return null;
        String ip=value.trim();if(ip.isEmpty()||ip.length()>45)return null;
        if(ip.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")){
            String[] parts=ip.split("\\.");List<String> normalized=new ArrayList<>();
            for(String part:parts){int n=Integer.parseInt(part);if(n>255)return null;normalized.add(String.valueOf(n));}
            return String.join(".",normalized);
        }
        if(ip.contains(":")&&ip.matches("[0-9a-fA-F:.]+"))try{return InetAddress.getByName(ip).getHostAddress();}catch(Exception ignored){}
        return null;
    }
}
