package pl.investassist.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.support.PropertiesLoaderUtils;

class ApplicationPropertiesTest {

  // Open-in-view would hold a DB connection during market-data and LLM calls
  @Test
  void openSessionInViewIsDisabled() throws IOException {
    var properties = PropertiesLoaderUtils.loadAllProperties("application.properties");

    assertThat(properties.getProperty("spring.jpa.open-in-view")).isEqualTo("false");
  }
}
