package org.stypox.dicio.skills.calculator

import net.objecthunter.exp4j.ExpressionBuilder
import org.dicio.numbers.ParserFormatter
import org.dicio.numbers.unit.Number
import org.dicio.skill.context.SkillContext
import org.dicio.skill.skill.SkillInfo
import org.dicio.skill.skill.SkillOutput
import org.dicio.skill.standard.StandardRecognizerData
import org.dicio.skill.standard.StandardRecognizerSkill
import org.dicio.skill.standard.util.MatchHelper
import org.stypox.dicio.sentences.Sentences.Calculator
import org.stypox.dicio.sentences.Sentences.CalculatorOperators
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

private val WORD_REGEX = Regex("\\p{L}+")
private const val OPERATOR_THRESHOLD = 0.3f
private const val OPERATOR_PHRASE_THRESHOLD = 0.8f

private fun recognizeOperator(
    parserFormatter: ParserFormatter?,
    operatorRecognizerData: StandardRecognizerData<CalculatorOperators>,
    text: String,
    minScore: Float,
): CalculatorOperators? {
    val (score, result) = operatorRecognizerData.score(MatchHelper(parserFormatter, text), text)
    return if (score.scoreIn01Range() < minScore) null else result
}

/**
 * Vosk frequently transcribes French "deux" as "de" in calculator phrases (e.g. "calcul de fois
 * sept"). Inside a calculator expression only, rewrite standalone "de" to "deux" when it is
 * adjacent to a number/operator on the left or to an operator on the right. This keeps operator
 * phrases like "racine carrée de neuf" and "calcul de deux fois sept" intact, and never touches
 * durations or dates parsed by dicio-numbers.
 */
internal fun normalizeFrenchDeInCalculation(
    parserFormatter: ParserFormatter?,
    operatorRecognizerData: StandardRecognizerData<CalculatorOperators>,
    calculation: String,
): String {
    if (parserFormatter == null) return calculation
    val words = WORD_REGEX.findAll(calculation).toList()
    var result = calculation

    // Iterate from right to left so earlier word ranges stay valid after replacements.
    for (index in words.indices.reversed()) {
        if (words[index].value.lowercase(Locale.ROOT) != "de") continue

        val leftWord = words.getOrNull(index - 1)?.value
        // Use integer values only, so fraction words like "moitié" or "quart" are not
        // mistaken for a preceding number in phrases such as "moitié de dix".
        val leftIsNumber = leftWord != null &&
            parserFormatter.extractNumber(leftWord).parseFirstIfInteger() != null
        val leftIsOperator = leftWord != null &&
            recognizeOperator(
                parserFormatter, operatorRecognizerData, " $leftWord ", OPERATOR_PHRASE_THRESHOLD
            ) != null
        val rightIsOperator = rightIsOperator(
            parserFormatter, operatorRecognizerData, calculation, words, index + 1
        )

        if (leftIsNumber || leftIsOperator || rightIsOperator) {
            val word = words[index]
            result = result.substring(0, word.range.first) +
                "deux" +
                result.substring(word.range.last + 1)
        }
    }
    return result
}

private fun rightIsOperator(
    parserFormatter: ParserFormatter,
    operatorRecognizerData: StandardRecognizerData<CalculatorOperators>,
    calculation: String,
    words: List<MatchResult>,
    startIndex: Int,
): Boolean {
    for (endIndex in startIndex..minOf(words.size - 1, startIndex + 2)) {
        val slice = calculation.substring(
            words[startIndex].range.first,
            words[endIndex].range.last + 1,
        )
        if (recognizeOperator(
                parserFormatter, operatorRecognizerData, " $slice ", OPERATOR_PHRASE_THRESHOLD
            ) != null
        ) {
            return true
        }
    }
    return false
}

class CalculatorSkill(
    correspondingSkillInfo: SkillInfo,
    data: StandardRecognizerData<Calculator>,
    private val operatorRecognizerData: StandardRecognizerData<CalculatorOperators>,
) : StandardRecognizerSkill<Calculator>(correspondingSkillInfo, data) {

    private fun getOperation(
        ctx: SkillContext,
        operatorSection: StandardRecognizerData<CalculatorOperators>,
        text: String
    ): CalculatorOperators? {
        return recognizeOperator(ctx.parserFormatter, operatorSection, text, OPERATOR_THRESHOLD)
    }

    private fun numberToString(decimalFormat: DecimalFormat, number: Number): String {
        return if (number.isDecimal) {
            decimalFormat.format(number.decimalValue())
        } else {
            number.integerValue().toString()
        }
    }

    override suspend fun generateOutput(ctx: SkillContext, inputData: Calculator): SkillOutput {
        val textWithNumbers: List<Any>? = when (inputData) {
            is Calculator.Calculate -> inputData.calculation
        }?.let { normalizeFrenchDeInCalculation(ctx.parserFormatter, operatorRecognizerData, it) }
            ?.let { ctx.parserFormatter?.extractNumber(it)?.parseMixedWithText() }
        if (textWithNumbers.isNullOrEmpty()
            || (textWithNumbers.size == 1 && textWithNumbers[0] !is Number)) {
            return CalculatorOutput(null, "", "")
        }

        var firstNumber: Number
        var i: Int
        if (textWithNumbers[0] is Number) {
            firstNumber = textWithNumbers[0] as Number
            i = 1
        } else {
            firstNumber = textWithNumbers[1] as Number
            if (getOperation(ctx, operatorRecognizerData, textWithNumbers[0] as String)
                == CalculatorOperators.Subtraction
            ) {
                firstNumber = firstNumber.multiply(-1)
            }
            i = 2
        }

        val decimalFormat = DecimalFormat("#.##", DecimalFormatSymbols(ctx.locale))
        val inputInterpretation = StringBuilder(numberToString(decimalFormat, firstNumber))

        var currentVariableNumber = 0
        val variables: MutableMap<String, Double> = HashMap()
        variables["_0"] = if (firstNumber.isDecimal)
            firstNumber.decimalValue()
        else
            firstNumber.integerValue().toDouble()

        val expressionString = StringBuilder()
        expressionString.append("_").append(currentVariableNumber)
        ++currentVariableNumber
        while (i < textWithNumbers.size) {
            val operation: CalculatorOperators
            if (textWithNumbers[i] is Number) {
                operation = CalculatorOperators.Addition
            } else if (i + 1 < textWithNumbers.size) {
                operation = getOperation(ctx, operatorRecognizerData, textWithNumbers[i] as String)
                    ?: CalculatorOperators.Addition // perform addition by default
                ++i
            } else {
                break
            }
            var number = textWithNumbers[i] as Number
            ++i
            when (operation) {
                CalculatorOperators.Addition -> {
                    val op = if (number.lessThan(0)) "-" else "+"
                    inputInterpretation.append(" $op ")
                    expressionString.append(op)
                    number = if (number.lessThan(0)) number.multiply(-1) else number
                }
                CalculatorOperators.Subtraction -> {
                    inputInterpretation.append(" - ")
                    expressionString.append("-")
                }
                CalculatorOperators.Multiplication -> {
                    inputInterpretation.append(" x ")
                    expressionString.append("*")
                }
                CalculatorOperators.Division -> {
                    inputInterpretation.append(" ÷ ")
                    expressionString.append("/")
                }
                CalculatorOperators.Power -> {
                    inputInterpretation.append(" ^ ")
                    expressionString.append("^")
                }
                CalculatorOperators.SquareRoot -> {
                    // TODO unimplemented, this way of building expressions doesn't allow for unary
                    //  operations
                    inputInterpretation.append(" + ")
                    expressionString.append("+")
                }
            }

            variables["_$currentVariableNumber"] = if (number.isDecimal)
                number.decimalValue()
            else
                number.integerValue().toDouble()

            expressionString.append("_").append(currentVariableNumber)
            ++currentVariableNumber
            inputInterpretation.append(numberToString(decimalFormat, number))
        }
        inputInterpretation.append(" =")

        val result = ExpressionBuilder(expressionString.toString())
            .variables(variables.keys)
            .build()
            .setVariables(variables)
            .evaluate()

        return CalculatorOutput(
            result = numberToString(decimalFormat, Number(result)),
            spokenResult = ctx.parserFormatter!!
                .niceNumber(result)
                .get(),
            inputInterpretation = inputInterpretation.toString(),
        )
    }
}
