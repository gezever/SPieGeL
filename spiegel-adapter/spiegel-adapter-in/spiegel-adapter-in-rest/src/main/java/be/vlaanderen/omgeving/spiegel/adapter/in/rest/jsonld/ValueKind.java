package be.vlaanderen.omgeving.spiegel.adapter.in.rest.jsonld;

/**
 * The kind of value for which a term of a context stands. Every value has exactly one, so that a
 * term never holds a value of another shape (FR-3 of feature 003).
 *
 * @param name a keyword of JSON-LD, or the IRI of a datatype
 */
record ValueKind(String name) {

  /** Another resource or a blank node. */
  static final ValueKind LINK = new ValueKind("@id");

  /** Text with a language. A term for it takes text without one as well. */
  static final ValueKind LANGUAGE = new ValueKind("@language");

  /** Text without a language. */
  static final ValueKind TEXT = new ValueKind("http://www.w3.org/2001/XMLSchema#string");

  static ValueKind datatype(String iri) {
    return new ValueKind(iri);
  }
}
