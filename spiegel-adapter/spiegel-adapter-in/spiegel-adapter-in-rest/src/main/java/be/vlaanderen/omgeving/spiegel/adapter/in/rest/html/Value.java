package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import java.util.List;

/**
 * A value of a property. Exactly one of its parts is not {@code null}.
 *
 * @param link a resource
 * @param literal a text, number, date and the like
 * @param nested a blank node, with its properties
 * @param reference a blank node that is elsewhere on the page
 * @param items the members of a list
 * @param other what no other part can show, such as a statement about a statement
 */
public record Value(
    Name link,
    Literal literal,
    Nested nested,
    Reference reference,
    List<Value> items,
    String other) {

  /**
   * @param text the text as it is in the data, with its language
   * @param datatype the name of its datatype, or {@code null} if that needs no mention
   * @param direction {@code ltr} or {@code rtl}, or {@code null} if the data does not say
   */
  public record Literal(Text text, String datatype, String direction) {}

  /**
   * @param anchor its identifier on this page
   * @param properties its properties; none if the description says nothing about it
   */
  public record Nested(String anchor, List<Property> properties) {}

  /**
   * @param label its label, or {@code null} if it has none
   * @param anchor its identifier on this page
   */
  public record Reference(Text label, String anchor) {}

  static Value of(Name link) {
    return new Value(link, null, null, null, null, null);
  }

  static Value of(Literal literal) {
    return new Value(null, literal, null, null, null, null);
  }

  static Value of(Nested nested) {
    return new Value(null, null, nested, null, null, null);
  }

  static Value of(Reference reference) {
    return new Value(null, null, null, reference, null, null);
  }

  static Value of(List<Value> items) {
    return new Value(null, null, null, null, items, null);
  }

  static Value of(String other) {
    return new Value(null, null, null, null, null, other);
  }
}
