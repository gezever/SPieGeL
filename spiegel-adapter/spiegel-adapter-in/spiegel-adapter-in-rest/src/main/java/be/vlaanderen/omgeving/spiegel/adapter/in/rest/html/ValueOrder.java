package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import java.math.BigDecimal;
import java.text.Collator;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Node;
import org.apache.jena.vocabulary.RDF;

/**
 * The order of properties and values on a page, which does not depend on that of the triples
 * (AC-1.7 of feature 005): numbers by size, then texts by language and name, then links by name,
 * and then blank nodes.
 */
final class ValueOrder {

  /** Numbers with more digits are texts here, because comparing them could take long. */
  private static final int MAX_DIGITS = 100;

  private static final Set<String> NUMBERS =
      Set.of(
          "decimal",
          "integer",
          "double",
          "float",
          "long",
          "int",
          "short",
          "byte",
          "nonNegativeInteger",
          "positiveInteger",
          "nonPositiveInteger",
          "negativeInteger",
          "unsignedLong",
          "unsignedInt",
          "unsignedShort",
          "unsignedByte");

  private static final Set<String> DATES_AND_TRUTH =
      Set.of(
          "date",
          "dateTime",
          "dateTimeStamp",
          "time",
          "gYear",
          "gYearMonth",
          "gMonth",
          "gMonthDay",
          "gDay",
          "boolean");

  /** The properties that come first, in this order. */
  private static final List<Node> FIRST =
      List.of(RDF.type.asNode(), Labels.KINDS.get(0), Labels.KINDS.get(1), Labels.KINDS.get(2));

  private final Languages languages;
  private final Collator collator;

  ValueOrder(Languages languages) {
    this.languages = languages;
    // An instance of its own for each page, because one would make pages wait for each other
    collator = Collator.getInstance(Locale.forLanguageTag(languages.tags().getFirst()));
  }

  /** Whether a datatype speaks for itself, so that a page does not name it. */
  static boolean speaksForItself(String datatype) {
    return isIn(NUMBERS, datatype)
        || isIn(DATES_AND_TRUTH, datatype)
        || datatype.equals(XSDDatatype.XSDstring.getURI())
        || datatype.equals(RDF.langString.getURI())
        || datatype.equals(RDF.dirLangString.getURI());
  }

  private static boolean isIn(Set<String> names, String datatype) {
    String namespace = XSDDatatype.XSD + "#";
    return datatype.startsWith(namespace) && names.contains(datatype.substring(namespace.length()));
  }

  /** Orders names. Case and accents only decide between names that are otherwise the same. */
  Comparator<Name> names() {
    return Comparator.<Name, Text>comparing(Name::text, texts()).thenComparing(Name::iri);
  }

  private Comparator<Text> texts() {
    return Comparator.<Text, String>comparing(Text::text, collator::compare)
        .thenComparing(Text::text);
  }

  Comparator<Property> properties() {
    return Comparator.<Property>comparingInt(property -> rank(property.name().iri()))
        .thenComparing(Property::name, names());
  }

  private static int rank(String property) {
    for (int i = 0; i < FIRST.size(); i++) {
      if (FIRST.get(i).getURI().equals(property)) {
        return i;
      }
    }
    return FIRST.size();
  }

  /** Orders literals. */
  int compare(Node left, Node right) {
    BigDecimal leftNumber = number(left);
    BigDecimal rightNumber = number(right);
    int order;
    if (leftNumber != null && rightNumber != null) {
      order = leftNumber.compareTo(rightNumber);
    } else if (leftNumber != null || rightNumber != null) {
      return leftNumber != null ? -1 : 1;
    } else {
      Text leftText = Labels.textOf(left);
      Text rightText = Labels.textOf(right);
      order =
          Integer.compare(
              languages.rank(leftText.language()), languages.rank(rightText.language()));
      if (order == 0) {
        order = texts().compare(leftText, rightText);
      }
    }
    return order != 0 ? order : BlankNodes.key(left).compareTo(BlankNodes.key(right));
  }

  private static BigDecimal number(Node literal) {
    String text = literal.getLiteralLexicalForm().strip();
    if (text.length() > MAX_DIGITS || !isIn(NUMBERS, literal.getLiteralDatatypeURI())) {
      return null;
    }
    try {
      return new BigDecimal(text);
    } catch (NumberFormatException e) {
      return null; // such as INF, or a value that is wrong
    }
  }
}
