package pl.investassist.portfolio.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.time.LocalDate;
import java.time.LocalDateTime;
import pl.investassist.config.ClockConfig;

public class WarsawNotFutureValidator implements ConstraintValidator<WarsawNotFuture, LocalDateTime> {

  @Override
  public boolean isValid(LocalDateTime value, ConstraintValidatorContext context) {
    if (value == null) {
      return true;
    }
    LocalDate todayWarsaw = LocalDate.ofInstant(context.getClockProvider().getClock().instant(), ClockConfig.WARSAW);
    return !value.toLocalDate().isAfter(todayWarsaw);
  }
}
