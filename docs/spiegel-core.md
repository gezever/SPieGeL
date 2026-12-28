# SPieGeL core

## Basis: Cool URIs

I am building a linked data service with Spring Boot. The basic specification of a linked data service can be found in [Cool URIs for the Semantic Web](https://www.w3.org/TR/cooluris/).

Of its solution patterns, we want to support 4.1 and 4.2:

- [4.1 Hash URIs](https://www.w3.org/TR/cooluris/#hashuri)
- [4.2 303 URIs forwarding to One Generic Document](https://www.w3.org/TR/cooluris/#r303gendocument)

We do not support 4.3 303 URIs forwarding to Different Documents.

Sections [4.6](https://www.w3.org/TR/cooluris/#linking) and [4.7](https://www.w3.org/TR/cooluris/#implementation) are also relevant.

We do not necessarily follow the `/id/` pattern for resource identifiers and the corresponding `/doc/` pattern for a document/representation of that resource. This is the default, but it must be configurable through URI templates in the (YAML) configuration of the deployed application. What matters most is the mechanism.

## Configurability

An important aspect is that it must be possible to deploy the application in different contexts and setups (through configuration):

- **Data:** the pattern of a resource id, the URI of a resource (the `/id/` pattern in the Cool URIs specification), is not fixed. Datasets can describe resources with other URI patterns (the resource id). The resources in a dataset do not necessarily have the same resource id pattern.
- **Representation/document logic:** the translation of a resource id, the unique URI of a resource, to the URL of a description/document of that resource (e.g. the `/doc/` pattern) is not fixed either. We do want these to be bookmarkable URLs. But the URL, the description endpoint, and the redirect rules from a resource id to its description/document must be configurable.
- **Deployment setup:** redirect and document endpoints can depend on the deployment and the intermediate architecture. It may be decided to have redirects handled by intermediate architecture (i.e. reverse proxies).
- **The mechanism** specified in Cool URIs is therefore very important. But the resource id and document URLs must be configurable.

There can of course be defaults, but these can be overridden through configuration.

Redirect endpoints are optional. The real core of the application is the description/document endpoints.

## Kinds of endpoints

However, the application is not only a linked data service as described in the Cool URIs specification, although that must be its core functionality. It also provides other kinds of (optional) endpoints and functionality that can be enabled and configured:

- redirect endpoints
- description/document endpoints
- SPARQL query endpoints
- domain-specific HTML endpoints (portal/landing page)
- endpoints to static content (i.e. JSON-LD context files)
- collection/list endpoints
- ontology/vocabulary endpoints
- ...

For each kind/type of endpoint, several concrete endpoints can be configured through URI templates. The URI templates can contain variables and regex patterns. Each such concretely configured endpoint can then have specific configuration attached to it (data source to be queried, resource URI resolver, allowed profiles with their queries and HTML view, particular behaviour, ...).

It must be possible to map an incoming HTTP request to one of these configured endpoints. The configuration already contains everything needed for the further handling of the mapped request. The specific request mapping is therefore configured in the YAML configuration (and not through `@RestController` annotations; it is a kind of dynamic routing based on configuration). The code that ultimately interprets and handles this configuration must be integrated with Spring Boot and Spring MVC as much as possible.

These are the different kinds of endpoints. I give the kinds of endpoints a name only to be able to name them and refer to them in this document; this name does not necessarily correspond to other documentation in this project.

### 1. "Redirect" endpoints

These are the "resource id" endpoints that perform a redirect based on a configured rule. These rules can contain placeholders that must be filled in with variables from the matched URI template.

Redirect endpoints are optional, and it must be possible to configure them or leave them out depending on the chosen setup (redirects can, after all, also be implemented by reverse proxies etc.).

### 2. "Document" endpoints

These are the endpoints that return a representation, a description, of a resource in a format determined by content negotiation. This is the core functionality of the application.

These endpoints are also configured through URI templates, either very generic or very specific ones. In the YAML configuration, each URI template has specific configuration attached to it (directly or indirectly) that is needed for the further handling of the incoming request mapped to it (for example: the data source to be queried, the supported profiles with, for each profile, the queries to be executed, the HTML view and the JSON-LD context, ...). The URI templates can also contain variables that can be used as placeholders in the configuration and/or captured as a map of variables that can be used where needed in the further handling of the request (for example to fill in certain placeholders in queries to be executed).

These are also the endpoints where real content negotiation must be supported to determine the desired format of the HTTP response (the description of a resource according to a particular format and profile).

This is a document endpoint. It is therefore important that the exact resource identifier can be determined from the incoming request, the mapped URI template and its associated configuration. After all, the configured data source must be queried to obtain a description of this resource identifier. The configuration bound to the URI template must therefore support this. This may again depend on the setup of the deployment environment.

It must also be possible for an HTTP client to query the description endpoints directly (i.e. without a redirect), so they can be captured in a hyperlink (bookmarkable).

### 3. "SPARQL" endpoints

These are the endpoints that act as a SPARQL endpoint on a configured data source (see [SPARQL 1.1 Protocol](https://www.w3.org/TR/sparql11-protocol/)). These endpoints are also configured through URI templates, with the specific data source that is queried. Content negotiation takes place here too.

### 4. "Home/Portal" endpoints

Specific HTML endpoints that lead to a home or portal page.

### 5. Collection/List endpoints

### 6. Static content endpoints

I.e. JSON-LD context.

### 7. "Spring Boot actuator" endpoints

### 8. "Other" endpoints

Endpoints that I am not thinking of now or that are custom.

## Deployment setups

The application must also be able to work under different deployment setups (i.e. the infrastructure behind which the application is deployed, e.g. directly reachable, reverse proxies, load balancers, Kubernetes, ...). It must therefore be possible to configure the application differently depending on the setup, if necessary.

### Single tenant

The simplest case is that we deploy one application per tenant/domain. The base URL of a resource id (URI) can then be configured per deployed instance.

### Multi-tenant

If we want one deployed instance to support multiple tenants (domains), it must be possible to determine the tenant (the domain) of an incoming request. This can be:

- **host-based:** it must be possible to determine the hostname (the domain) of the original HTTP client request;
- **path-based:** the reverse proxy forwards to a particular domain-specific path.

Each tenant has its own endpoint configurations. Data sources may be shared.
