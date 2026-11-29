package pl.investassist.expense.classifier;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import pl.investassist.expense.ExpenseSupport;

@Component
public class PiiScrubber {

  private static final Pattern EMAIL_PATTERN =
      Pattern.compile("\\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}\\b");
  private static final Pattern POLISH_IBAN_PATTERN =
      Pattern.compile("\\bPL\\s?\\d{2}(?:[\\s-]?\\d{4}){6}\\b", Pattern.CASE_INSENSITIVE);
  private static final Pattern GENERIC_IBAN_PATTERN =
      Pattern.compile(
          "\\b[A-Z]{2}\\d{2}(?:[\\s-]?[A-Z0-9]{4}){1,7}(?:[\\s-]?[A-Z0-9]{1,4})?\\b",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern POLISH_NRB_SPACED_PATTERN =
      Pattern.compile("\\b\\d{2}(?:[\\s-]?\\d{4}){6}\\b");
  private static final Pattern POLISH_NRB_COMPACT_PATTERN =
      Pattern.compile("\\b\\d{26}\\b");
  private static final Pattern POLISH_NIP_PATTERN =
      Pattern.compile("\\b\\d{3}-\\d{3}-\\d{2}-\\d{2}\\b|\\b\\d{3}-\\d{2}-\\d{2}-\\d{3}\\b");
  private static final Pattern MASKED_CARD_PATTERN = Pattern.compile(
      "(?<!\\w)(?:"
          + "\\d{4}[\\s-]?\\d{2}[*xX]{2}[\\s-]?[*xX]{4}[\\s-]?\\d{4}|"
          + "\\d{1,6}[\\s-]?[*xX]{2,8}[\\s-]?[*xX]{2,8}[\\s-]?\\d{4}|"
          + "\\d[*xX]{3}[\\s-]?[*xX]{4}[\\s-]?[*xX]{4}[\\s-]?\\d{4}|"
          + "[*xX]{4}[\\s-]?[*xX]{4}[\\s-]?[*xX]{4}[\\s-]?\\d{4}|"
          + "\\d{4}[\\s-]?[*xX]{4}[\\s-]?[*xX]{4}[\\s-]?\\d{4}"
          + ")(?!\\w)");
  private static final Pattern CARD_NUMBER_PATTERN =
      Pattern.compile("\\b(?:\\d{4}[\\s-]){3}\\d{1,7}\\b|\\b\\d{13,19}\\b");
  private static final Pattern INTL_PHONE_PATTERN =
      Pattern.compile("(?<!\\w)\\+\\d{1,3}(?:[\\s-]?\\d){7,12}\\b");
  private static final Pattern GROUPED_PHONE_PATTERN =
      Pattern.compile("\\b\\d{3}[\\s-]\\d{3}[\\s-]\\d{3}\\b");
  private static final Pattern LONG_NUMERIC_ID_PATTERN =
      Pattern.compile("\\b\\d{8,}\\b");

  private static final Pattern STREET_ADDRESS_PATTERN = Pattern.compile(
      "(?iu)\\b(?:ulica|ul\\.|al\\.|os\\.)\\s*\\p{L}[\\p{L}.\\- ]{1,40}?\\s+\\d+[a-z]?"
          + "(?:\\s*(?:/|m\\.)\\s*\\d+[a-z]?)?\\b");
  private static final Pattern POSTAL_CITY_PATTERN =
      Pattern.compile("(?u)\\b\\d{2}-\\d{3}\\s+\\p{Lu}[\\p{L}\\-]+");
  private static final Pattern CAPITALIZED_PAIR_PATTERN = Pattern.compile(
      "(?u)(?<![\\p{L}])(\\p{Lu}[\\p{L}'\\-]+)[ ]+(?=(\\p{Lu}[\\p{L}'\\-]+))");
  private static final Pattern SURNAME_SUFFIX_PATTERN =
      Pattern.compile("(?:ski|ska|cki|cka|dzki|dzka|czyk|wicz|ak|ek|uk)$");

  private static final Set<String> FIRST_NAMES = Set.of(
      ("adam adrian agata agnieszka aleksander aleksandra alicja andrzej aneta anna antoni artur "
          + "barbara bartosz beata bogdan boguslaw dagmara damian daniel dariusz dawid dominik "
          + "dominika dorota edyta elzbieta emilia ewa ewelina filip franciszek gabriela grazyna "
          + "grzegorz halina hanna henryk hubert igor irena iwona izabela jacek jadwiga jakub jan "
          + "janina janusz jaroslaw jerzy joanna jolanta jozef julia justyna kacper kamil kamila "
          + "karol karolina katarzyna kazimierz kinga klaudia konrad kornel krystian krystyna "
          + "krzysztof leszek lukasz maciej magdalena malgorzata marcin marek maria mariola "
          + "mariusz marlena marta martyna mateusz michal mieczyslaw miroslaw monika natalia "
          + "nikola norbert oliwia olga patrycja patryk paulina pawel piotr przemyslaw radoslaw "
          + "rafal renata robert roman ryszard sandra sebastian slawomir stanislaw stefan "
          + "sylwester sylwia szymon tadeusz teresa tomasz urszula waldemar weronika wieslaw "
          + "wiktor wiktoria wioletta wlodzimierz wojciech zbigniew zdzislaw zofia zuzanna "
          + "zygmunt").split(" "));

  private static final Set<String> NON_SURNAMES = Set.of(
      "przelew", "blik", "sklep", "market", "apteka", "bar", "firma", "sp", "zwrot", "za",
      "faktura", "czynsz", "oplata", "tytul", "tytulem");

  // Replaces a full name in either word order, ignoring case and Polish diacritics
  public static String redactName(String text, String name, String placeholder) {
    if (text == null || name == null || name.trim().length() < 3) {
      return text;
    }
    List<String> parts = new ArrayList<>();
    for (String part : ExpenseSupport.toAsciiLower(name).trim().split("\\s+")) {
      parts.add(diacriticInsensitive(part));
    }
    String forward = String.join("[\\s,.]+", parts);
    Collections.reverse(parts);
    String backward = String.join("[\\s,.]+", parts);
    return Pattern.compile(
            "(?<![\\p{L}])(?:" + forward + "|" + backward + ")(?![\\p{L}])",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)
        .matcher(text)
        .replaceAll(Matcher.quoteReplacement(placeholder));
  }

  private static String diacriticInsensitive(String asciiWord) {
    StringBuilder regex = new StringBuilder();
    for (char c : asciiWord.toCharArray()) {
      String variants = switch (c) {
        case 'a' -> "a\u0105";
        case 'c' -> "c\u0107";
        case 'e' -> "e\u0119";
        case 'l' -> "l\u0142";
        case 'n' -> "n\u0144";
        case 'o' -> "o\u00f3";
        case 's' -> "s\u015b";
        case 'z' -> "z\u017a\u017c";
        default -> null;
      };
      regex.append(variants != null ? "[" + variants + "]" : Pattern.quote(String.valueOf(c)));
    }
    return regex.toString();
  }

  private static String scrubPersonNames(String input) {
    Matcher m = CAPITALIZED_PAIR_PATTERN.matcher(input);
    StringBuilder out = new StringBuilder();
    int copied = 0;
    int from = 0;
    while (m.find(from)) {
      String first = ExpenseSupport.toAsciiLower(m.group(1));
      String second = ExpenseSupport.toAsciiLower(m.group(2));
      boolean person = (FIRST_NAMES.contains(first) && !NON_SURNAMES.contains(second))
          || (FIRST_NAMES.contains(second) && SURNAME_SUFFIX_PATTERN.matcher(first).find());
      if (person) {
        out.append(input, copied, m.start()).append("[NAME]");
        copied = m.end(2);
        from = copied;
      } else {
        from = m.end(1);
      }
    }
    return out.append(input.substring(copied)).toString();
  }

  public String scrub(String rawText) {
    if (rawText == null || rawText.isBlank()) {
      return "";
    }
    String text = rawText.replace("\r\n", "\n").replace('\r', '\n');
    text = text.replaceAll("[\\t\\p{Zs}]+", " ");
    text = EMAIL_PATTERN.matcher(text).replaceAll("[EMAIL]");
    text = POLISH_IBAN_PATTERN.matcher(text).replaceAll("[IBAN]");
    text = scrubGenericIbans(text);
    text = POLISH_NRB_SPACED_PATTERN.matcher(text).replaceAll("[ACCOUNT]");
    text = POLISH_NRB_COMPACT_PATTERN.matcher(text).replaceAll("[ACCOUNT]");
    text = MASKED_CARD_PATTERN.matcher(text).replaceAll("[CARD]");
    text = CARD_NUMBER_PATTERN.matcher(text).replaceAll("[CARD]");
    text = POLISH_NIP_PATTERN.matcher(text).replaceAll("[TAX_ID]");
    text = INTL_PHONE_PATTERN.matcher(text).replaceAll("[PHONE]");
    text = GROUPED_PHONE_PATTERN.matcher(text).replaceAll("[PHONE]");
    text = LONG_NUMERIC_ID_PATTERN.matcher(text).replaceAll("[ID]");
    text = STREET_ADDRESS_PATTERN.matcher(text).replaceAll("[ADDRESS]");
    text = POSTAL_CITY_PATTERN.matcher(text).replaceAll("[ADDRESS]");
    text = scrubPersonNames(text);
    text = text.replaceAll("[ \\t\\u00A0\\u202F]+", " ");
    text = text.replaceAll(" *\\n *", "\n");
    text = text.replaceAll("\\n{3,}", "\n\n");
    return text.trim();
  }

  private static String scrubGenericIbans(String input) {
    Matcher m = GENERIC_IBAN_PATTERN.matcher(input);
    StringBuilder sb = new StringBuilder();
    while (m.find()) {
      String token = m.group();
      long digitCount = token.chars().filter(Character::isDigit).count();
      long compactLen = token.replaceAll("[\\s-]", "").length();
      if (compactLen >= 10 && compactLen <= 34 && digitCount >= 8) {
        m.appendReplacement(sb, "[IBAN]");
      } else {
        m.appendReplacement(sb, Matcher.quoteReplacement(token));
      }
    }
    m.appendTail(sb);
    return sb.toString();
  }
}
