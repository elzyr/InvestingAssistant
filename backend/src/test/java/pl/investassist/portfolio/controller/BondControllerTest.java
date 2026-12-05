package pl.investassist.portfolio.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class BondControllerTest {

  private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new BondController()).build();

  @Test
  void getFamilies_returnsEveryFamilyWithTermAndRateType() throws Exception {
    mockMvc.perform(get("/api/bonds/families"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(8))
        .andExpect(jsonPath("$[0].family").value("OTS"))
        .andExpect(jsonPath("$[0].termMonths").value(3))
        .andExpect(jsonPath("$[0].rateType").value("FIXED"))
        .andExpect(jsonPath("$[0].payout").value("AT_MATURITY"))
        .andExpect(jsonPath("$[1].family").value("ROR"))
        .andExpect(jsonPath("$[1].rateType").value("NBP_REF"))
        .andExpect(jsonPath("$[1].payout").value("COUPON"))
        .andExpect(jsonPath("$[7].family").value("ROD"))
        .andExpect(jsonPath("$[7].termMonths").value(144))
        .andExpect(jsonPath("$[7].rateType").value("CPI"));
  }
}
