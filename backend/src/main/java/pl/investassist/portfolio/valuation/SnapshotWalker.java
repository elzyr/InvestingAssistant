package pl.investassist.portfolio.valuation;

import java.time.LocalDate;

/** Replays the ledger forward and values the portfolio at successive dates. */
final class SnapshotWalker {

  private final ValuationInput input;
  private final Ledger ledger;
  private boolean degraded;

  SnapshotWalker(ValuationInput input) {
    this.input = input;
    this.ledger = new Ledger(input.market().instruments(), input.transactions());
  }

  PortfolioSnapshot snapshotAt(LocalDate date) {
    ledger.advanceTo(date);
    PortfolioSnapshot snapshot = PortfolioSnapshot.of(ledger, HoldingValuer.Context.of(input, date));
    degraded |= snapshot.degraded();
    return snapshot;
  }

  boolean degraded() {
    return degraded;
  }
}
