package io.taskgrid.api;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.*;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
@Component
public class RequestFilter extends OncePerRequestFilter {
 protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)throws ServletException,IOException{
  String id=req.getHeader("X-Request-ID");if(id==null||!id.matches("[a-zA-Z0-9_-]{1,64}"))id=UUID.randomUUID().toString();
  res.setHeader("X-Request-ID",id);MDC.put("requestId",id);
  try{if(req.getContentLengthLong()>262144){res.sendError(413);return;}chain.doFilter(req,res);}finally{MDC.remove("requestId");}
 }
}
