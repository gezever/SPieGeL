package be.vlaanderen.omgeving.spiegel.model;

import java.util.List;

/** The terms of the Hydra Core Vocabulary with which SPieGeL describes paged lists (ADR 0015). */
public final class Hydra {

  public static final String PREFIX = "hydra";
  public static final String NAMESPACE = "http://www.w3.org/ns/hydra/core#";

  /** The class of a list. */
  public static final String COLLECTION_CLASS = NAMESPACE + "Collection";

  /** The class of a page. */
  public static final String PAGE_CLASS = NAMESPACE + "PartialCollectionView";

  /** From a resource to a list. */
  public static final String COLLECTION = NAMESPACE + "collection";

  /** From a list to what its members have in common. */
  public static final String MEMBER_ASSERTION = NAMESPACE + "memberAssertion";

  public static final String SUBJECT = NAMESPACE + "subject";
  public static final String PROPERTY = NAMESPACE + "property";
  public static final String MEMBER = NAMESPACE + "member";

  /** From a list to a page. */
  public static final String VIEW = NAMESPACE + "view";

  public static final String FIRST = NAMESPACE + "first";
  public static final String PREVIOUS = NAMESPACE + "previous";
  public static final String NEXT = NAMESPACE + "next";

  public static final List<String> CLASSES = List.of(COLLECTION_CLASS, PAGE_CLASS);

  public static final List<String> PROPERTIES =
      List.of(COLLECTION, MEMBER_ASSERTION, SUBJECT, PROPERTY, MEMBER, VIEW, FIRST, PREVIOUS, NEXT);

  private Hydra() {}
}
