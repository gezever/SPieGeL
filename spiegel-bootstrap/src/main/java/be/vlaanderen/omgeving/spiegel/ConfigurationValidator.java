package be.vlaanderen.omgeving.spiegel;

import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.validation.Errors;
import org.springframework.validation.Validator;

/**
 * Reports what {@link ConfigurationMapper} finds wrong, together with the violations of the
 * constraints on {@link SpiegelProperties}, so that start-up names all of them at once.
 */
final class ConfigurationValidator implements Validator {

  private final ConfigurableEnvironment environment;

  /**
   * @param environment the configuration as it was written
   */
  ConfigurationValidator(ConfigurableEnvironment environment) {
    this.environment = environment;
  }

  @Override
  public boolean supports(Class<?> type) {
    return SpiegelProperties.class.equals(type);
  }

  @Override
  public void validate(Object target, Errors errors) {
    for (String violation : RoleNames.violations(environment)) {
      errors.reject("configuration", violation);
    }
    for (String violation : ConfigurationMapper.map((SpiegelProperties) target).violations()) {
      errors.reject("configuration", violation);
    }
  }
}
