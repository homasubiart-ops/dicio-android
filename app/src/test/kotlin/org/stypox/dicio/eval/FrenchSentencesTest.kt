package org.stypox.dicio.eval

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.doubles.shouldBeGreaterThan
import io.kotest.matchers.doubles.shouldBeLessThan
import io.kotest.matchers.floats.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import org.dicio.numbers.ParserFormatter
import org.dicio.numbers.unit.Number
import org.dicio.skill.standard.StandardRecognizerData
import org.dicio.skill.standard.util.MatchHelper
import org.stypox.dicio.sentences.Sentences
import java.util.Locale

/**
 * Guards against sentence-compiler grammar mistakes in the French sentence YAML files:
 * `|` separates alternatives of a single slot only, so multi-word alternatives must be
 * parenthesized or split across separate lines.
 */
class FrenchSentencesTest : StringSpec({
    val formatter = ParserFormatter(Locale.FRANCE)
    val LANG = "fr"

    fun <T> StandardRecognizerData<T>.score01(input: String): Double {
        return score(MatchHelper(formatter, input), input).first.scoreIn01Range().toDouble()
    }

    fun assertBest(data: StandardRecognizerData<*>, input: String, minScore: Double = 0.85) {
        val score = data.score01(input)
        score shouldBeGreaterThan minScore
    }

    "calculator recognizes French trigger phrases and captures the expression" {
        val calculator = Sentences.Calculator[LANG]!!
        for (input in listOf(
            "calcule deux fois sept",
            "calculer quatre vingt seize plus neuf",
            "calculez combien font huitante trois fois deux",
            "combien font deux fois sept",
            "combien fait deux plus deux",
            "combien vaut cent divisé par quatre",
            "quelle est la valeur de trois fois trois",
            "évalue deux puissance trois",
            "résous dix moins quatre",
            "calcul de sept sur deux",
        )) {
            assertBest(calculator, input)
        }

        val (score, result) = calculator.score(MatchHelper(formatter, "calcule deux fois sept"), "calcule deux fois sept")
        score.scoreIn01Range() shouldBeGreaterThan 0.85f
        (result as Sentences.Calculator.Calculate).calculation!!.trim() shouldBe "deux fois sept"
    }

    "calculator operators match French operator words without requiring extra words" {
        val operators = Sentences.CalculatorOperators[LANG]!!
        val (_, multiplication) = operators.score(MatchHelper(formatter, " fois "), " fois ")
        multiplication shouldBe Sentences.CalculatorOperators.Multiplication
        val (_, addition) = operators.score(MatchHelper(formatter, " plus "), " plus ")
        addition shouldBe Sentences.CalculatorOperators.Addition
        val (_, subtraction) = operators.score(MatchHelper(formatter, " moins "), " moins ")
        subtraction shouldBe Sentences.CalculatorOperators.Subtraction
        val (_, division) = operators.score(MatchHelper(formatter, " sur "), " sur ")
        division shouldBe Sentences.CalculatorOperators.Division

        val mixed = formatter.extractNumber("deux fois sept").parseMixedWithText()
        mixed.size shouldBe 3
        (mixed[0] as Number).integerValue() shouldBe 2
        mixed[1] shouldBe " fois "
        (mixed[2] as Number).integerValue() shouldBe 7
    }

    "flashlight recognizes bare nouns/verbs and both on and off without overlapping" {
        val flashlight = Sentences.Flashlight[LANG]!!
        for (input in listOf(
            "lampe",
            "lumière",
            "lampe torche",
            "lampe de poche",
            "torche",
            "allume",
            "allumer",
            "allumez",
            "active",
            "allume la lampe torche",
            "allume la lampe de poche",
            "active la torche",
            "lampe torche on",
        )) {
            val (score, result) = flashlight.score(MatchHelper(formatter, input), input)
            score.scoreIn01Range() shouldBeGreaterThan 0.85f
            result shouldBe Sentences.Flashlight.TurnOn
        }
        for (input in listOf(
            "éteins",
            "éteindre",
            "éteind",
            "éteint",
            "éteins la lampe torche",
            "éteins la lampe de poche",
            "coupe la torche",
            "lampe de poche off",
        )) {
            val (score, result) = flashlight.score(MatchHelper(formatter, input), input)
            score.scoreIn01Range() shouldBeGreaterThan 0.85f
            result shouldBe Sentences.Flashlight.TurnOff
        }

        // "éteins" alone belongs to the flashlight, not to the listening skill
        val listening = Sentences.Listening[LANG]!!
        listening.score01("éteins") shouldBeLessThan 0.85
        for (input in listOf("mute", "muet", "coupe", "désactive", "silence")) {
            val (score, result) = listening.score(MatchHelper(formatter, input), input)
            score.scoreIn01Range() shouldBeGreaterThan 0.85f
            result shouldBe Sentences.Listening.Stop
        }
    }

    "timer recognizes French durations including un quart d'heure" {
        val timer = Sentences.Timer[LANG]!!
        val (score, result) = timer.score(
            MatchHelper(formatter, "règle un minuteur de un quart d'heure"),
            "règle un minuteur de un quart d'heure"
        )
        score.scoreIn01Range() shouldBeGreaterThan 0.85f
        (result as Sentences.Timer.Set).duration!!.toJavaDuration().toMinutes() shouldBe 15

        val (score2, result2) = timer.score(
            MatchHelper(formatter, "mets une alarme dans une heure et demie"),
            "mets une alarme dans une heure et demie"
        )
        score2.scoreIn01Range() shouldBeGreaterThan 0.85f
        (result2 as Sentences.Timer.Set).duration!!.toJavaDuration().toMinutes() shouldBe 90
    }

    "other French skills match representative phrases" {
        assertBest(Sentences.Joke[LANG]!!, "raconte moi une blague")
        assertBest(Sentences.Notify[LANG]!!, "lis moi mes notifications")
        assertBest(Sentences.Translation[LANG]!!, "traduis bonjour en anglais")
        assertBest(Sentences.Navigation[LANG]!!, "navigue vers la tour eiffel")
        assertBest(Sentences.LocatePhone[LANG]!!, "ou est mon telephone")
        assertBest(Sentences.CurrentTime[LANG]!!, "quelle heure est il")
        assertBest(Sentences.Open[LANG]!!, "ouvre l application maps")
        assertBest(Sentences.Search[LANG]!!, "cherche recettes de crepes sur internet")
        assertBest(Sentences.Telephone[LANG]!!, "appelle la maison")
        assertBest(Sentences.Media[LANG]!!, "joue de la musique")
        assertBest(Sentences.Lyrics[LANG]!!, "paroles de la musique")
        assertBest(Sentences.UtilYesNo[LANG]!!, "bien sur")
        assertBest(Sentences.Weather[LANG]!!, "météo à toulouse")
        assertBest(Sentences.Listening[LANG]!!, "réactive l écoute")
    }
})
