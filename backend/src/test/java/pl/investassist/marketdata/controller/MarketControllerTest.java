package pl.investassist.marketdata.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.validation.beanvalidation.MethodValidationInterceptor;
import pl.investassist.common.exception.GlobalExceptionHandler;
import pl.investassist.marketdata.dto.MarketQuoteResponse;
import pl.investassist.marketdata.port.PriceDataPort;
import pl.investassist.security.JwtAuthenticationFilter;

@ExtendWith(MockitoExtension.class)
class MarketControllerTest {

  @Mock
  private PriceDataPort priceDataPort;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    LocalValidatorFactoryBean validatorFactory = new LocalValidatorFactoryBean();
    validatorFactory.afterPropertiesSet();
    ProxyFactory proxyFactory = new ProxyFactory(new MarketController(priceDataPort));
    proxyFactory.addAdvice(new MethodValidationInterceptor(validatorFactory.getValidator()));
    mockMvc = MockMvcBuilders.standaloneSetup(proxyFactory.getProxy())
        .setControllerAdvice(new GlobalExceptionHandler(new StaticMessageSource()))
        .build();
  }

  @Test
  void getQuoteUppercasesSymbolAndReturnsFrontendShape() throws Exception {
    when(priceDataPort.getQuote("VWCE.DE")).thenReturn(new MarketQuoteResponse(
        "VWCE.DE", BigDecimal.TEN, null, null, null, "EUR", "db_fallback", false));

    mockMvc.perform(get("/api/market/prices/vwce.de"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.price").value(10))
        .andExpect(jsonPath("$.isUnavailable").value(false));
  }

  @Test
  void getQuoteRejectsInvalidSymbol() throws Exception {
    mockMvc.perform(get("/api/market/prices/{symbol}", "A".repeat(21)))
        .andExpect(status().isBadRequest());
    mockMvc.perform(get("/api/market/prices/{symbol}", "A B"))
        .andExpect(status().isBadRequest());

    verifyNoInteractions(priceDataPort);
  }

  @Test
  void marketEndpointsRequireToken() throws Exception {
    MockMvc secured = MockMvcBuilders.standaloneSetup(new MarketController(priceDataPort))
        .addFilters(new JwtAuthenticationFilter("01234567890123456789012345678901"))
        .build();

    secured.perform(get("/api/market/prices/VWCE.DE")).andExpect(status().isUnauthorized());
    verifyNoInteractions(priceDataPort);
  }
}
