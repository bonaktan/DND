package org.AngelosAura.app.game.map.memoization;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Verifies calculator arithmetic and corrections through typed input. */
final class CalculatorTest {
    /** Checks operator precedence, left-to-right evaluation, signed operands, and fractional results. */
    @ParameterizedTest
    @CsvSource({
        "123 + 456,579",
        "123 - 456,-333",
        "123 x 4,492",
        "-123 * -4,492",
        "492/4,123",
        "9/2,4.5",
        "2 + 3 X 4 - 8 / 4,12",
        "24/4*2,12",
        "20-5-3,12",
        "2--3x-4,-10",
        "9/2+1,5.5"
    })
    void evaluatesExpressions(String expression, String expected) {
        var calculator = new Calculator();
        type(calculator, expression);
        calculator.evaluate();
        assertEquals("= " + expected, calculator.result());
    }

    /** Checks that input errors can be corrected and clearing removes both the expression and result. */
    @Test
    void correctsInvalidInput() {
        var calculator = new Calculator();
        type(calculator, "12/3+8/");
        calculator.evaluate();
        assertEquals("Enter at least two whole numbers with operators.", calculator.result());
        calculator.edit('0');
        calculator.evaluate();
        assertEquals("Cannot divide by zero.", calculator.result());
        type(calculator, "\b2");
        assertEquals("12/3+8/2", calculator.input());
        assertEquals("", calculator.result());
        calculator.evaluate();
        assertEquals("= 8", calculator.result());
        calculator.clear();
        assertEquals("", calculator.input());
        assertEquals("", calculator.result());
    }

    /** Types n characters in O(n) average and worst-case time and O(1) auxiliary space. */
    private static void type(Calculator calculator, String expression) {
        expression.chars().forEach(character -> calculator.edit((char) character));
    }
}
