package be.vlaanderen.omgeving.spiegel.adapter.in.rest.mapper;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.PagedProperty;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemException;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemType;
import be.vlaanderen.omgeving.spiegel.model.ListPage;
import be.vlaanderen.omgeving.spiegel.model.ResourceList;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import be.vlaanderen.omgeving.spiegel.model.exception.ResourceNotFoundException;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.web.context.request.WebRequest;

/**
 * The parameters that address the paged lists of a resource (ADR 0015): {@code _property}, the
 * prefixed name of a large property, and {@code _page}, a number from 1.
 */
public final class ListParameters {

  private static final String PROPERTY = "_property";
  private static final String PAGE = "_page";

  /** Without a sign or zeros in front, so that every page has one URI. */
  private static final Pattern PAGE_NUMBER = Pattern.compile("[1-9][0-9]*");

  /** The longest number that always fits in an {@code int}. No list has more pages. */
  private static final int MAX_DIGITS = 9;

  private ListParameters() {}

  static ResourceList list(String documentUri, PagedProperty property) {
    String uri = documentUri + "?" + PROPERTY + "=" + property.name();
    return new ResourceList(property.iri(), uri, uri + "&" + PAGE + "=");
  }

  /** The URL of a page in one format, with the suffix of that format in the path. */
  public static String withSuffix(SpResource resource, ListPage page, String suffix) {
    String documentUri = resource.documentUri();
    return documentUri + suffix + page.uri().substring(documentUri.length());
  }

  /**
   * Reads which page is asked for. The value of {@code _property} is only compared with the names
   * in the configuration, and goes nowhere else.
   *
   * @param resource the resource, with the lists for {@code properties} in the same order
   * @param properties the large properties of the endpoint
   * @return the page, or {@code null} if the request is for the description itself
   * @throws ProblemException if the parameters are not valid
   * @throws ResourceNotFoundException if there can be no such page
   */
  public static ListPage read(
      WebRequest request, SpResource resource, List<PagedProperty> properties) {
    String property = single(request, PROPERTY);
    String page = single(request, PAGE);
    if (property == null) {
      if (page != null) {
        throw invalid("_page needs a _property.");
      }
      return null;
    }
    if (property.isEmpty()) {
      throw invalid("_property is empty.");
    }
    if (page != null && !PAGE_NUMBER.matcher(page).matches()) {
      throw invalid("_page is not a whole number from 1.");
    }
    for (int i = 0; i < properties.size(); i++) {
      if (properties.get(i).name().equals(property)
          && (page == null || page.length() <= MAX_DIGITS)) {
        return new ListPage(resource.lists().get(i), page == null ? 1 : Integer.parseInt(page));
      }
    }
    throw new ResourceNotFoundException(resource, true);
  }

  private static String single(WebRequest request, String name) {
    String[] values = request.getParameterValues(name);
    if (values == null) {
      return null;
    }
    if (values.length > 1) {
      throw invalid(name + " is there more than once.");
    }
    return values[0];
  }

  private static ProblemException invalid(String detail) {
    return new ProblemException(ProblemType.INVALID_REQUEST, detail);
  }
}
