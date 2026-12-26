package com.galactique.gestionecole.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class DisplayMoneyTests {
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
		"50000.00 | XAF | 50 000 FCFA", "1250000 | XOF | 1 250 000 FCFA", "0 | XAF | 0 FCFA", "45000.50 | XAF | 45 000,50 FCFA",
		"-100.00 | XOF | -100 FCFA", "70 | USD | 70,00 USD" })
	void amountsUseTheFrenchFormatAndTheUsualCurrencyName(BigDecimal amount, String currency, String expected) {
		assertThat(DisplayMoney.format(amount, currency).replaceAll("[\\u00A0\\u202F]", " ")).isEqualTo(expected);
	}
}
