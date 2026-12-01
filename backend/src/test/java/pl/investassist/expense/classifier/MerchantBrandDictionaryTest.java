package pl.investassist.expense.classifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import pl.investassist.expense.enums.ExpenseCategory;

class MerchantBrandDictionaryTest {

  private final MerchantNormalizer normalizer = new MerchantNormalizer();

  @Test
  void loadsEveryBrandInOrderAndMapsItsCategory() {
    List<MerchantNormalizer.CanonicalBrand> brands = MerchantNormalizer.readBrands(
        getClass().getResourceAsStream("/expense/merchant-brands.json"));

    assertThat(brands).hasSize(233);
    assertThat(brands).extracting(MerchantNormalizer.CanonicalBrand::key)
        .doesNotHaveDuplicates()
        .startsWith("biedronka")
        .endsWith("obligacje");
    assertThat(brands).allSatisfy(brand ->
        assertThat(normalizer.lookupBrandCategory(brand.key())).isEqualTo(brand.category()));
    assertThat(normalizer.lookupBrandCategory("biedronka")).isEqualTo(ExpenseCategory.GROCERIES);
    assertThat(normalizer.lookupBrandCategory("not_a_brand")).isNull();
  }

  @Test
  void rejectsMissingOrInvalidDictionary() {
    String valid = "{\"key\":\"a\",\"display\":\"A\",\"category\":\"GROCERIES\",\"patterns\":[\"a\"]}";

    assertRejected(null);
    assertRejected(json("[]"));
    assertRejected(json("not json"));
    assertRejected(json("[" + valid + "," + valid + "]"));
    assertRejected(json("[" + valid.replace("GROCERIES", "UNKNOWN") + "]"));
    assertRejected(json("[" + valid.replace("\"A\"", "\"\"") + "]"));
    assertRejected(json("[" + valid.replace("[\"a\"]", "[]") + "]"));
    assertRejected(json("[" + valid.replace("[\"a\"]", "[\"Abc\"]") + "]"));
    assertRejected(json("[" + valid.replace("[\"a\"]", "[\"żabka\"]") + "]"));
  }

  private static InputStream json(String content) {
    return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
  }

  private static void assertRejected(InputStream input) {
    assertThatThrownBy(() -> MerchantNormalizer.readBrands(input))
        .isInstanceOf(IllegalStateException.class);
  }
}
