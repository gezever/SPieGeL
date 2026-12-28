package be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.filter.RequestFilter;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.html.ErrorPage;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.html.Pages;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.mapper.TenantFinder;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

/** Makes the page of an error for a client that would have got a page (Story 5 of feature 005). */
@Slf4j
@Component
class ErrorPages {

  /**
   * What the form of an error adds to it.
   *
   * @param page the page, or {@code null} if the error is JSON
   * @param headers the headers for this form, with its {@code Content-Type}
   */
  record Answer(byte[] page, HttpHeaders headers) {}

  private final TenantFinder tenants;
  private final ErrorForm form;
  private final Pages pages;

  ErrorPages(TenantFinder tenants, ErrorForm form, Pages pages) {
    this.tenants = tenants;
    this.form = form;
    this.pages = pages;
  }

  /** The tenant of a request, also if Tomcat could not read all of it. */
  Optional<TenantConfiguration> tenant(HttpServletRequest request) {
    String path = RequestFilter.path(request);
    return request.getServerName() == null || path == null
        ? Optional.empty()
        : tenants.find(request.getServerName(), path);
  }

  /**
   * @param seconds after how many seconds the client can try again, or {@code null}
   */
  Answer answer(ProblemType type, Long seconds, HttpServletRequest request) {
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
    byte[] page = null;
    try {
      TenantConfiguration tenant = tenant(request).orElse(null);
      ErrorForm.Choice choice = form.choose(request, tenant);
      if (choice.negotiated()) {
        headers.add(HttpHeaders.VARY, HttpHeaders.ACCEPT);
      }
      if (choice.page()) {
        page =
            pages.error(
                tenant, new ErrorPage(type.id(), seconds, RequestFilter.identifier(request)));
        headers.addAll(Pages.headers(tenant));
        headers.setContentType(Pages.CONTENT_TYPE);
      }
    } catch (RuntimeException e) {
      // It must not hide the first error, which is then answered in JSON
      log.error("The page of an error cannot be made", e);
    }
    return new Answer(page, headers);
  }
}
