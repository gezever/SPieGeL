package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantConfiguration;
import java.util.List;

/**
 * What every page has, whatever is on it.
 *
 * @param language the language of SPieGeL's own texts
 * @param tenant the name of the tenant, or {@code null} if there is none
 * @param stylesheet the path of the stylesheet, or {@code null} without a tenant
 * @param icon the path of the icon, or {@code null} without a tenant
 * @param content the anchor of the main part of the page
 */
public record Frame(String language, Text tenant, String stylesheet, String icon, String content) {

  static final String CONTENT = "content";

  /** The frame of an answer that belongs to no tenant. */
  private static final Frame WITHOUT_TENANT = new Frame("en", null, null, null, CONTENT);

  /**
   * @param tenant the tenant of the page, or {@code null} if there is none
   */
  static Frame of(TenantConfiguration tenant) {
    if (tenant == null) {
      return WITHOUT_TENANT;
    }
    String language = tenant.pages().languages().spoken();
    return new Frame(
        language,
        // The page has one language, so its name is in that one if it can be
        new Languages(List.of(language)).best(tenant.pages().names()).orElseThrow(),
        Assets.stylesheet(tenant.base()),
        Assets.icon(tenant.base()),
        CONTENT);
  }

  Frame withContent(String anchor) {
    return new Frame(language, tenant, stylesheet, icon, anchor);
  }
}
