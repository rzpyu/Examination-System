package com.exam.security;

import org.slf4j.MDC;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import javax.servlet.*;
import javax.servlet.http.*;
import java.io.IOException;
import java.util.UUID;

@Component @Order(org.springframework.core.Ordered.HIGHEST_PRECEDENCE)
public class RequestTraceFilter extends OncePerRequestFilter {
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain) throws ServletException,IOException {
        String id=request.getHeader("X-Request-ID");
        if(id==null || !id.matches("[a-zA-Z0-9-]{16,64}")) id=UUID.randomUUID().toString();
        MDC.put("requestId",id);response.setHeader("X-Request-ID",id);
        try {chain.doFilter(request,response);} finally {MDC.remove("requestId");}
    }
}
