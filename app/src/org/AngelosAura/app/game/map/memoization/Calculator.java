package org.AngelosAura.app.game.map.memoization;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.regex.Pattern;

/**
 * Stores and evaluates the arithmetic typed into the Memoization calculator.
 *
 * <p>A bounded text buffer holds two signed whole numbers and one operator, matching the form of a door clue. The calculator evaluates those numbers
 * directly and uses up to 34 significant digits for division.
 */
public final class Calculator {
    private static final int MAX_LENGTH = 48;
    private static final Pattern EXPRESSION = Pattern.compile(" *([+-]?[0-9]+) *([+*/xX-]) *([+-]?[0-9]+) *");

    private final StringBuilder input = new StringBuilder(MAX_LENGTH);
    private String result = "";

    /** Appends an arithmetic character or erases the last character in constant time and space. */
    public void edit(char key) {
        if (key == '\b' && !input.isEmpty()) {
            input.setLength(input.length() - 1);
        } else if (input.length() < MAX_LENGTH && ((key >= '0' && key <= '9') || " +-*/xX".indexOf(key) >= 0)) {
            input.append(key);
        } else {
            return;
        }
        result = "";
    }

    /**
     * Evaluates the typed expression or displays a message when the calculation is invalid.
     *
     * <p>The pattern separates the operator from the signed operands, and decimal arithmetic keeps whole-number results exact. Division uses 34
     * significant digits if rounding is needed.
     *
     * <p>Time: O(1) average and worst case with the fixed 48-character input limit.<br>
     * Space: O(1) average and worst case with the same limit.
     */
    public void evaluate() {
        var expression = EXPRESSION.matcher(input);
        if (!expression.matches()) {
            result = "Enter two whole numbers and an operator.";
            return;
        }
        var left = new BigDecimal(expression.group(1));
        var right = new BigDecimal(expression.group(3));
        char operator = expression.group(2).charAt(0);
        if (operator == '/' && right.signum() == 0) {
            result = "Cannot divide by zero.";
            return;
        }
        var value =
                switch (operator) {
                    case '+' -> left.add(right);
                    case '-' -> left.subtract(right);
                    case '/' -> left.divide(right, MathContext.DECIMAL128);
                    default -> left.multiply(right);
                };
        result = "= " + value.stripTrailingZeros().toPlainString();
    }

    /** Clears the expression and result in constant time and space. */
    public void clear() {
        input.setLength(0);
        result = "";
    }

    /** Copies the current expression in linear time and space in its length. */
    public String input() {
        return input.toString();
    }

    /** Returns the last result or error in constant time and space. */
    public String result() {
        return result;
    }
}
