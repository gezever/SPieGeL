package be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem;

/** Thrown when a request has to be answered with a problem. */
public class ProblemException extends RuntimeException {

  private final ProblemType type;
  private final boolean dependsOnAccept;

  /**
   * Creates a problem.
   *
   * @param type the type
   * @param detail an explanation for the client; it never holds text from the request or from a
   *     data source
   */
  public ProblemException(ProblemType type, String detail) {
    this(type, detail, false);
  }

  private ProblemException(ProblemType type, String detail, boolean dependsOnAccept) {
    super(detail);
    this.type = type;
    this.dependsOnAccept = dependsOnAccept;
  }

  /** Creates a {@code not-acceptable} problem that another {@code Accept} header might prevent. */
  public static ProblemException notAcceptableByHeader(String detail) {
    return new ProblemException(ProblemType.NOT_ACCEPTABLE, detail, true);
  }

  ProblemType type() {
    return type;
  }

  boolean dependsOnAccept() {
    return dependsOnAccept;
  }
}
