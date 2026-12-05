package pl.investassist.portfolio.controller;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pl.investassist.portfolio.dto.PortfolioTransferDto;
import pl.investassist.portfolio.dto.request.CreatePortfolioRequest;
import pl.investassist.portfolio.dto.response.PortfolioResponse;
import pl.investassist.portfolio.service.PortfolioService;
import pl.investassist.portfolio.service.PortfolioTransferService;

@RestController
@RequestMapping("/api/portfolios")
public class PortfolioController {
  private final PortfolioService portfolioService;
  private final PortfolioTransferService portfolioTransferService;

  public PortfolioController(
      PortfolioService portfolioService, PortfolioTransferService portfolioTransferService) {
    this.portfolioService = portfolioService;
    this.portfolioTransferService = portfolioTransferService;
  }

  @PostMapping
  public PortfolioResponse createPortfolio(
      @RequestHeader("X-User-Id") UUID userId, @Valid @RequestBody CreatePortfolioRequest request) {
    return portfolioService.createPortfolio(userId, request);
  }

  @GetMapping
  public List<PortfolioResponse> getAllPortfolios(
      @RequestHeader("X-User-Id") UUID userId) {
    return portfolioService.getAllPortfolios(userId);
  }

  @GetMapping("/{portfolioId}/export")
  public PortfolioTransferDto exportPortfolio(
      @RequestHeader("X-User-Id") UUID userId, @PathVariable UUID portfolioId) {
    return portfolioTransferService.exportPortfolio(userId, portfolioId);
  }

  @PostMapping("/import")
  @ResponseStatus(HttpStatus.CREATED)
  public PortfolioResponse importPortfolio(
      @RequestHeader("X-User-Id") UUID userId, @Valid @RequestBody PortfolioTransferDto request) {
    return portfolioTransferService.importPortfolio(userId, request);
  }
}
