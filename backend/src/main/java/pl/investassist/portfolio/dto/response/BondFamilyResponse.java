package pl.investassist.portfolio.dto.response;

import pl.investassist.portfolio.valuation.BondFamily;
import pl.investassist.portfolio.valuation.BondFamily.Payout;
import pl.investassist.portfolio.valuation.BondFamily.RateType;

public record BondFamilyResponse(
    BondFamily family, int termMonths, RateType rateType, Payout payout) {

  public static BondFamilyResponse from(BondFamily family) {
    return new BondFamilyResponse(
        family, family.termMonths(), family.rateType(), family.payout());
  }
}
