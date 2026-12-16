package org.AngelosAura.app.game.map.memoization;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.regex.Pattern;

/**
 * Stores and evaluates the arithmetic typed into the Memoization calculator.
 *
 * <p>A bounded text buffer holds signed whole numbers and arithmetic operators. Evaluation keeps a running sum and the current product or quotient.
 *
 * <p>Space: O(1) average and worst case with the fixed 48-character input limit.
 */
public final class Calculator {
    private static final int MAX_LENGTH = 48;
    private static final Pattern OPERAND = Pattern.compile(" *([+-]?[0-9]+) *");
    private static final String INVALID_EXPRESSION = "Enter at least two whole numbers with operators.";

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
     * <p>A matcher scans signed operands in order. The current term absorbs multiplication and division before it is added to the running total.
     * Within each precedence level, operators are evaluated left to right. Division rounds to 34 significant digits when needed.
     *
     * <p>Time: O(1) average and worst case with the fixed 48-character input limit.<br>
     * Space: O(1) average and worst case with the same limit.
     */
    public void evaluate() {
        var operand = OPERAND.matcher(input);
        if (!operand.lookingAt() || operand.end() == input.length()) {
            result = INVALID_EXPRESSION;
            return;
        }

        var total = BigDecimal.ZERO;
        var term = new BigDecimal(operand.group(1));
        char pendingAddition = '+';
        while (operand.end() < input.length()) {
            int operatorIndex = operand.end();
            char operator = input.charAt(operatorIndex);
            if ("+-*/xX".indexOf(operator) < 0 || !operand.region(operatorIndex + 1, input.length()).lookingAt()) {
                result = INVALID_EXPRESSION;
                return;
            }

            var right = new BigDecimal(operand.group(1));
            switch (operator) {
                case '+', '-' -> {
                    total = pendingAddition == '+' ? total.add(term) : total.subtract(term);
                    pendingAddition = operator;
                    term = right;
                }
                case '/' -> {
                    if (right.signum() == 0) {
                        result = "Cannot divide by zero.";
                        return;
                    }
                    term = term.divide(right, MathContext.DECIMAL128);
                }
                default -> term = term.multiply(right);
            }
        }
        var value = pendingAddition == '+' ? total.add(term) : total.subtract(term);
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
