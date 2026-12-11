package org.cytoscape.cyChart.internal.view;

import java.awt.Font;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.text.DecimalFormat;
import java.text.NumberFormat;
import java.text.ParseException;
import java.util.function.DoubleConsumer;

import javax.swing.JTextField;
import javax.swing.SwingConstants;

/**
 * A text field holding a number.  The value is committed when the user hits
 * Return or leaves the field; then the listener is told.  Setting the number
 * from code doesn't tell the listener.
 */
public class NumberField extends JTextField {
	private static final long serialVersionUID = 1L;
	private static final NumberFormat PLAIN = new DecimalFormat("#,##0.###");
	private static final NumberFormat SMALL = new DecimalFormat("0.###E0");

	private final DoubleConsumer onEdit;
	private double number = 0;

	public NumberField(DoubleConsumer onEdit) {
		super(6);
		this.onEdit = onEdit;
		setHorizontalAlignment(SwingConstants.RIGHT);
		setFont(getFont().deriveFont(Font.PLAIN, 10f));
		setText(format(number));

		addActionListener(e -> commit());
		addFocusListener(new FocusAdapter() {
			@Override public void focusLost(FocusEvent e) { commit(); }
		});
		// Only characters that can be part of a number
		addKeyListener(new KeyAdapter() {
			@Override public void keyTyped(KeyEvent e) {
				char c = e.getKeyChar();
				if (Character.isISOControl(c)) return;
				if (!(Character.isDigit(c) || c == '.' || c == ',' || c == '-' || c == 'e' || c == 'E'))
					e.consume();
			}
		});
	}

	public double getNumber() 	{ return number; }

	public void setNumber(double value) {
		if (Double.isNaN(value) || Double.isInfinite(value)) return;
		number = value;
		setText(format(value));
	}

	private void commit() {
		String text = getText().trim();
		if (text.isEmpty()) {
			setText(format(number));
			return;
		}
		double value;
		try {
			value = Double.parseDouble(text.replace(",", ""));
		} catch (NumberFormatException e) {
			try {
				value = PLAIN.parse(text).doubleValue();
			} catch (ParseException ex) {
				setText(format(number));		// keep the old number
				return;
			}
		}
		boolean changed = value != number;
		setNumber(value);
		if (changed && onEdit != null)
			onEdit.accept(value);
	}

	public static String format(double d) {
		double a = Math.abs(d);
		if (a != 0 && (a < 0.001 || a >= 1e9))
			return SMALL.format(d);
		return PLAIN.format(d);
	}
}
