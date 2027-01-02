package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

/**
 * Where the links of a page lead. The data of a test environment often has the IRIs of production.
 * A link to one of those then leads to the same path in the environment itself.
 *
 * @param dataBase how the IRIs in the data start, without a slash at the end; {@code null} if they
 *     need no change
 * @param base the public address of the tenant, without a slash at the end
 */
public record LinkTarget(String dataBase, String base) {

  /** Every link is the IRI itself. */
  public static final LinkTarget UNCHANGED = new LinkTarget(null, null);

  String of(String iri) {
    if (dataBase == null || !isBelow(dataBase, iri)) {
      return iri;
    }
    // If this environment is below the address of the other, what is in it stays as it is
    if (isBelow(dataBase, base) && isBelow(base, iri)) {
      return iri;
    }
    return base + iri.substring(dataBase.length());
  }

  /**
   * The other way round: the URI that something in this environment has in the data.
   *
   * @param url a public URL of the tenant
   */
  public String inData(String url) {
    return dataBase == null ? url : dataBase + url.substring(base.length());
  }

  /** Not if only the text starts the same, as with a longer host name or another port. */
  private static boolean isBelow(String address, String iri) {
    return iri.startsWith(address)
        && (iri.length() == address.length() || "/?#".indexOf(iri.charAt(address.length())) >= 0);
  }
}
