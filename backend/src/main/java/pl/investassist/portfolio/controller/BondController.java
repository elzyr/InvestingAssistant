package pl.investassist.portfolio.controller;

import java.util.Arrays;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pl.investassist.portfolio.dto.response.BondFamilyResponse;
import pl.investassist.portfolio.valuation.BondFamily;

@RestController
@RequestMapping("/api/bonds")
public class BondController {

  @GetMapping("/families")
  public List<BondFamilyResponse> getFamilies() {
    return Arrays.stream(BondFamily.values()).map(BondFamilyResponse::from).toList();
  }
}
