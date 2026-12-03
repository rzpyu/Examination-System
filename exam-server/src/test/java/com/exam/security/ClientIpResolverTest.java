package com.exam.security;

import org.junit.jupiter.api.*;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import static org.junit.jupiter.api.Assertions.*;

class ClientIpResolverTest {
    ClientIpResolver resolver=new ClientIpResolver("10.244.0.0/16");
    MockHttpServletRequest request(String peer,String header){MockHttpServletRequest r=new MockHttpServletRequest();r.setRemoteAddr(peer);if(header!=null)r.addHeader("X-Real-IP",header);return r;}
    @AfterEach void reset(){RequestContextHolder.resetRequestAttributes();}
    @Test void directCallerCannotForgeForwardingHeaders(){MockHttpServletRequest r=request("198.51.100.12","203.0.113.99");r.addHeader("X-Forwarded-For","203.0.113.98");assertEquals("198.51.100.12",resolver.resolve(r));}
    @Test void trustedImmediateProxyProvidesOneLiteralIpv4(){assertEquals("192.0.2.8",resolver.resolve(request("10.244.89.1","192.0.2.8")));}
    @Test void ipv6AndMappedIpv4AreNormalized(){assertEquals("2001:db8:0:0:0:0:0:8",resolver.resolve(request("10.244.89.1","2001:db8::8")));assertEquals("192.0.2.8",resolver.resolve(request("::ffff:10.244.89.1","::ffff:192.0.2.8")));}
    @Test void invalidHeaderOrDuplicateValuesFallBackToPeer(){for(String s:new String[]{"999.1.1.1","localhost","1.2.3.4, 5.6.7.8","unknown","::1%eth0","1.2.3.4\nforged","123"})assertEquals("10.244.89.1",resolver.resolve(request("10.244.89.1",s)),s);MockHttpServletRequest r=request("10.244.89.1","1.2.3.4");r.addHeader("X-Real-IP","5.6.7.8");assertEquals("10.244.89.1",resolver.resolve(r));}
    @Test void forwardedForIsNeverTrusted(){MockHttpServletRequest r=request("10.244.89.1",null);r.addHeader("X-Forwarded-For","192.0.2.8");assertEquals("10.244.89.1",resolver.resolve(r));}
    @Test void absentRequestIsNullAndContextDoesNotLeak(){assertNull(resolver.current());RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request("198.51.100.12",null)));assertEquals("198.51.100.12",resolver.current());RequestContextHolder.resetRequestAttributes();assertNull(resolver.current());}
    @Test void proxyAllowlistIsConfigurable(){assertEquals("10.244.89.1",new ClientIpResolver("").resolve(request("10.244.89.1","192.0.2.8")));assertEquals("198.51.100.7",new ClientIpResolver("192.0.2.0/24").resolve(request("192.0.2.9","198.51.100.7")));}
}
