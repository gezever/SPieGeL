package be.vlaanderen.omgeving.spiegel.model;

import java.util.Objects;

/**
 * A page of a list.
 *
 * @param list the list
 * @param number the number of the page, from 1
 */
public record ListPage(ResourceList list, int number) {

  public ListPage {
    Objects.requireNonNull(list, "list");
    if (number < 1) {
      throw new IllegalArgumentException("The number of a page starts at 1");
    }
  }

  public String uri() {
    return list.pageUri(number);
  }
}
