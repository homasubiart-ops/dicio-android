package org.stypox.dicio.eval

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.floats.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import org.dicio.numbers.ParserFormatter
import org.dicio.numbers.unit.Number
import org.dicio.skill.standard.util.MatchHelper
import org.stypox.dicio.sentences.Sentences
import org.stypox.dicio.skills.calculator.normalizeFrenchDeInCalculation
import java.util.Locale

/**
 * Vosk often transcribes French "deux" as "de". Inside calculator expressions only, "de" must be
 * normalized back to "deux" when adjacent to a number/operator, without breaking operator phrases
 * like "racine carrée de neuf" or non-calculator skills (durations, dates).
 */
class FrenchCalculatorDeTest : StringSpec({
    val formatter = ParserFormatter(Locale.FRANCE)
    val operators = Sentences.CalculatorOperators["fr"]!!
    val calculator = Sentences.Calculator["fr"]!!

    fun normalized(input: String): String =
        normalizeFrenchDeInCalculation(formatter, operators, input)

    "de is normalized to deux next to an operator or number" {
        normalized(" de fois sept") shouldBe " deux fois sept"
        normalized(" de plus trois") shouldBe " deux plus trois"
        normalized("cinq plus de") shouldBe "cinq plus deux"
        normalized("deux de") shouldBe "deux deux"
        normalized(" de divisé par quatre") shouldBe " deux divisé par quatre"
    }

    "de is preserved in operator phrases and after calcul(de)" {
        normalized("racine carrée de neuf") shouldBe "racine carrée de neuf"
        normalized(" de deux fois sept") shouldBe " de deux fois sept"
        normalized(" moitié de dix") shouldBe " moitié de dix"
    }

    "calculator trigger does not consume de and normalization produces the right operands" {
        for (input in listOf("calcul de fois sept", "calcule de fois sept")) {
            val (score, result) = calculator.score(MatchHelper(formatter, input), input)
            score.scoreIn01Range() shouldBeGreaterThan 0.85f
            val calculation = (result as Sentences.Calculator.Calculate).calculation!!
            val pieces = formatter.extractNumber(normalized(calculation)).parseMixedWithText()
                .filter { it !is String || it.isNotBlank() }
            pieces.size shouldBe 3
            (pieces[0] as Number).integerValue() shouldBe 2
            pieces[1] shouldBe " fois "
            (pieces[2] as Number).integerValue() shouldBe 7
        }
    }
})
