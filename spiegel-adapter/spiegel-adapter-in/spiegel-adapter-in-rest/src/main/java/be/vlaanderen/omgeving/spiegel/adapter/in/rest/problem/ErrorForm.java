package be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantConfiguration;
import jakarta.servlet.http.HttpServletRequest;

/** Decides whether an error is a page or JSON (FR-4 of feature 005). */
public interface ErrorForm {

  /**
   * @param page whether the client would have got a page
   * @param negotiated whether its {@code Accept} header, or that there is none, decided this
   */
  record Choice(boolean page, boolean negotiated) {}

  /**
   * @param tenant the tenant of the request, or {@code null} if there is none
   */
  Choice choose(HttpServletRequest request, TenantConfiguration tenant);
}
