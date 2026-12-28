package be.vlaanderen.omgeving.spiegel.adapter.in.rest.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.extern.slf4j.Slf4j;
import org.apache.catalina.Globals;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Warns once when a request seems to come through a reverse proxy that is not configured. All its
 * clients then have one address, and so one limit (feature 002, AC-5.10). It looks at every
 * request, because without the forwarded host name such requests may match no tenant.
 */
@Slf4j
@Component
class UnknownProxyFilter extends OncePerRequestFilter {

  private final AtomicBoolean warned = new AtomicBoolean();

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    // Tomcat sets the attribute when it has used the headers of a configured proxy
    if (!warned.get()
        && request.getHeader("X-Forwarded-For") != null
        && request.getAttribute(Globals.REQUEST_FORWARDED_ATTRIBUTE) == null
        && warned.compareAndSet(false, true)) {
      log.warn(
          "A request has an X-Forwarded-For header, but the address it comes from is not a configured proxy. If it is the reverse proxy, all clients behind it now share one limit: add its address to server.tomcat.remoteip.internal-proxies. This is logged only once.");
    }
    chain.doFilter(request, response);
  }
}
