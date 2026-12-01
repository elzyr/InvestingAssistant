package pl.investassist.marketdata.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.validation.beanvalidation.MethodValidationInterceptor;
import pl.investassist.common.exception.GlobalExceptionHandler;
import pl.investassist.marketdata.dto.MarketQuoteResponse;
import pl.investassist.marketdata.dto.PortfolioStatsRequestDto;
import pl.investassist.marketdata.dto.PortfolioStatsResponseDto;
import pl.investassist.marketdata.port.MarketDataPort;
import pl.investassist.security.JwtAuthenticationFilter;

@ExtendWith(MockitoExtension.class)
class MarketControllerTest {

  @Mock
  private MarketDataPort marketDataPort;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    LocalValidatorFactoryBean validatorFactory = new LocalValidatorFactoryBean();
    validatorFactory.afterPropertiesSet();
    ProxyFactory proxyFactory = new ProxyFactory(new MarketController(marketDataPort));
    proxyFactory.addAdvice(new MethodValidationInterceptor(validatorFactory.getValidator()));
    mockMvc = MockMvcBuilders.standaloneSetup(proxyFactory.getProxy())
        .setControllerAdvice(new GlobalExceptionHandler(new StaticMessageSource()))
        .build();
  }

  @Test
  void getQuoteUppercasesSymbolAndReturnsFrontendShape() throws Exception {
    when(marketDataPort.getQuote("VWCE.DE")).thenReturn(new MarketQuoteResponse(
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

    verifyNoInteractions(marketDataPort);
  }

  @Test
  void portfolioStatsCapsHoldingsAndDefaultsBaseCurrency() throws Exception {
    when(marketDataPort.getPortfolioStats(any())).thenReturn(new PortfolioStatsResponseDto(
        null, null, null, List.of(), List.of(), java.util.Map.of(), java.util.Map.of()));
    String holdings = java.util.stream.IntStream.range(0, 51)
        .mapToObj(i -> "{\"symbol\":\"S" + i + "\",\"value\":" + (i + 1) + "}")
        .collect(java.util.stream.Collectors.joining(",", "{\"holdings\":[", "]}"));

    mockMvc.perform(post("/api/market/analytics/portfolio-stats")
            .contentType(MediaType.APPLICATION_JSON).content(holdings))
        .andExpect(status().isOk());

    ArgumentCaptor<PortfolioStatsRequestDto> sent = ArgumentCaptor.forClass(PortfolioStatsRequestDto.class);
    verify(marketDataPort).getPortfolioStats(sent.capture());
    org.assertj.core.api.Assertions.assertThat(sent.getValue().holdings()).hasSize(50);
    org.assertj.core.api.Assertions.assertThat(sent.getValue().baseCurrency()).isEqualTo("PLN");
  }

  @Test
  void portfolioStatsRejectsInvalidHolding() throws Exception {
    mockMvc.perform(post("/api/market/analytics/portfolio-stats")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"holdings\":[{\"symbol\":\"bad symbol\",\"value\":-1}]}"))
        .andExpect(status().isBadRequest());

    verifyNoInteractions(marketDataPort);
  }

  @Test
  void marketEndpointsRequireToken() throws Exception {
    MockMvc secured = MockMvcBuilders.standaloneSetup(new MarketController(marketDataPort))
        .addFilters(new JwtAuthenticationFilter("01234567890123456789012345678901"))
        .build();

    secured.perform(get("/api/market/prices/VWCE.DE")).andExpect(status().isUnauthorized());
    secured.perform(post("/api/market/analytics/portfolio-stats")
            .contentType(MediaType.APPLICATION_JSON).content("{\"holdings\":[]}"))
        .andExpect(status().isUnauthorized());
    verifyNoInteractions(marketDataPort);
  }
}
