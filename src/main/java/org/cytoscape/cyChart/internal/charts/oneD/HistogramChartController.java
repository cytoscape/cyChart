package org.cytoscape.cyChart.internal.charts.oneD;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;

import javax.swing.SwingUtilities;

import org.cytoscape.cyChart.internal.charts.AbstractChartController;
import org.cytoscape.cyChart.internal.charts.PlotPanel;
import org.cytoscape.cyChart.internal.model.CyChartManager;
import org.cytoscape.cyChart.internal.model.LinearRegression;
import org.cytoscape.model.CyColumn;
import org.cytoscape.service.util.CyServiceRegistrar;
import org.jfree.chart.JFreeChart;
import org.jfree.chart.axis.LogAxis;
import org.jfree.chart.axis.NumberAxis;
import org.jfree.chart.axis.ValueAxis;
import org.jfree.chart.plot.XYPlot;
import org.jfree.chart.renderer.xy.XYLineAndShapeRenderer;
import org.jfree.data.xy.XYSeries;
import org.jfree.data.xy.XYSeriesCollection;

/*
 * The one dimensional CyChart: a histogram of a numeric column.  Drag in the
 * plot to select a range of values (and the rows that have them); drag the
 * range's edges to resize it or its middle to move it.
 */
public class HistogramChartController extends AbstractChartController implements PlotPanel.Overlay {
	private static final long serialVersionUID = 1L;
	private static final int INTERACTIVE = 500;		// select while dragging when there are fewer bins than this
	private static final int MAX_BINS = 512;
	private static final int SLOP = 9;				// pixels: how close to an edge grabs it
	private static final int MIN_SELECTION = 10;	// pixels: a narrower new range is dropped
	private static final Color REGRESSION_COLOR = new Color(0xfb, 0xa7, 0x1b);

	private enum Drag { NONE, NEW, LEFT, RIGHT, MOVE }

	private CyColumn xColumn;
	private List<Double> values = new ArrayList<>();
	private String chartKey = null;			// column and transform the chart shows
	private double crossY = Double.NaN;		// the selection's cross bar, in data coordinates
	private String readout = null;			// position or range shown at the top right
	private Drag drag = Drag.NONE;
	private double anchorX, lastX;			// screen coordinates

	// ------------------------------------------------------
	public HistogramChartController(CyServiceRegistrar reg, CyChartManager mgr) {
		super(reg, false, mgr);
		PlotPanel panel = new PlotPanel(null, this);
		MouseAdapter mouse = new MouseAdapter() {
			@Override public void mouseMoved(MouseEvent e) 		{ onMoved(e); }
			@Override public void mouseExited(MouseEvent e) 	{ readout = null; plotPanel.repaint(); }
			@Override public void mousePressed(MouseEvent e) 	{ onPressed(e); }
			@Override public void mouseDragged(MouseEvent e) 	{ onDragged(e); }
			@Override public void mouseReleased(MouseEvent e) 	{ onReleased(e); }
		};
		panel.addMouseListener(mouse);
		panel.addMouseMotionListener(mouse);
		initialize(panel);
	}

	// ------------------------------------------------------
	/*
	 *  Create Filter: a column filter on the selected range
	 */
	@Override protected void makeFilter() {
		makeFilter(false);
	}

	// ------------------------------------------------------
	/*
	 * Rebuild the histogram for the chosen column, log setting and regression.
	 */
	@Override
	public void setParameters() {
		String name = (String) xAxisChoices.getSelectedItem();
		table = manager.getCurrentTable();
		xColumn = findColumn(name);
		readout = null;
		if (xColumn == null) {
			noHistogram("");
			return;
		}
		manager.setXColumn(xColumn);
		values = getColumnValues(xColumn);
		if (values.isEmpty()) {
			noHistogram("There are no values in "+name);
			return;
		}

		double min = Double.MAX_VALUE, max = -Double.MAX_VALUE;
		for (double v: values) {
			if (v < min) min = v;
			if (v > max) max = v;
		}
		setLogXAllowed(min > 0);
		boolean isInt = isIntegerColumn(xColumn);
		int total = values.size();

		String key = name + (isXLog ? "/log" : "");
		if (!key.equals(chartKey)) {
			hasSelection = false;
			crossY = Double.NaN;
			showXRange(min, max);
		}
		chartKey = key;

		// Bin the values: one bin per integer for integer columns, in log space when Log is on
		int n;
		double lo, width;
		if (isXLog) {
			lo = Math.log(min);
			double hi = Math.log(max);
			n = isInt ? (int) Math.min(MAX_BINS, max - min + 1) : Math.min(total, MAX_BINS);
			width = (hi - lo) / n;
		} else if (isInt) {
			double span = max - min + 1;
			n = (int) Math.min(span, MAX_BINS);
			lo = min;
			width = span / n;
		} else {
			n = Math.min(total, MAX_BINS);
			lo = min;
			width = (max - min) / n;
		}
		if (width <= 0) {			// all the values are the same
			n = 1;
			width = 1;
		}
		int[] counts = new int[n];
		for (double v: values) {
			double t = isXLog ? Math.log(v) : v;
			int bin = (int) ((t - lo) / width);
			counts[Math.max(0, Math.min(n - 1, bin))]++;
		}
		double[] binX = new double[n];
		for (int i = 0; i < n; i++) {
			double t = (isInt && !isXLog) ? lo + i * width : lo + (i + 0.5) * width;
			binX[i] = isXLog ? Math.exp(t) : t;
		}

		// Integer columns show counts, others the fraction of values
		XYSeries series = new XYSeries(name, false, true);
		double maxY = 0;
		for (int i = 0; i < n; i++) {
			double y = isInt ? counts[i] : (double) counts[i] / total;
			series.add(binX[i], y);
			maxY = Math.max(maxY, y);
		}
		XYSeriesCollection dataset = new XYSeriesCollection(series);
		XYLineAndShapeRenderer renderer = new XYLineAndShapeRenderer(true, false);
		renderer.setSeriesPaint(0, SERIES_COLOR);
		renderer.setSeriesStroke(0, new BasicStroke(2f));

		if (curveFit.isSelected())
			dataset.addSeries(logRegression(binX, counts, isInt ? 1 : total));
		renderer.setSeriesPaint(1, REGRESSION_COLOR);
		renderer.setSeriesStroke(1, new BasicStroke(2f));

		ValueAxis xAxis;
		if (isXLog) {
			xAxis = new LogAxis(name);
		} else {
			NumberAxis axis = new NumberAxis(name);
			axis.setAutoRangeIncludesZero(false);
			xAxis = axis;
		}
		if (max > min)
			xAxis.setRange(min, max);
		else
			xAxis.setRange(isXLog ? min / 2 : min - 1, isXLog ? max * 2 : max + 1);
		NumberAxis yAxis = new NumberAxis(isInt ? "Count" : "Fraction");
		yAxis.setRange(0, maxY > 0 ? maxY * 1.05 : 1);

		XYPlot plot = new XYPlot(dataset, xAxis, yAxis, renderer);
		plot.setBackgroundPaint(new Color(0xF8, 0xF4, 0xF8));
		plot.setDomainGridlinePaint(Color.LIGHT_GRAY);
		plot.setRangeGridlinePaint(Color.LIGHT_GRAY);
		JFreeChart chart = new JFreeChart(null, JFreeChart.DEFAULT_TITLE_FONT, plot, false);
		chart.setBackgroundPaint(getBackground());
		plotPanel.setChart(chart);

		final int bins = n;
		quietly(() -> interactive.setSelected(bins < INTERACTIVE));
		if (hasSelection)
			selectionChanged(false);
		else
			setStatus(total+" values from "+NumberFieldFormat.f(min)+" to "+NumberFieldFormat.f(max));
	}

	/*
	 * Fit log(height) against x (log x on a log axis) and return the fitted curve
	 */
	private XYSeries logRegression(double[] binX, int[] counts, double scale) {
		List<Double> xs = new ArrayList<>();
		List<Double> ys = new ArrayList<>();
		for (int i = 0; i < binX.length; i++) {
			if (counts[i] <= 0) continue;
			xs.add(isXLog ? Math.log(binX[i]) : binX[i]);
			ys.add(Math.log(counts[i] / scale));
		}
		XYSeries fit = new XYSeries("Log Regression", false, true);
		if (xs.size() < 2) return fit;
		LinearRegression lr = new LinearRegression(xs, ys);
		for (double x: binX)
			fit.add(x, Math.exp(lr.predict(isXLog ? Math.log(x) : x)));
		return fit;
	}

	/*
	 * Nothing to plot: the column is gone or has no values
	 */
	private void noHistogram(String message) {
		plotPanel.setChart(null);
		chartKey = null;
		hasSelection = false;
		values = new ArrayList<>();
		setLogXAllowed(false);
		setStatus(message);
	}

	/*
	 * Replot with or without the regression
	 */
	@Override
	protected void regression(boolean vis) {
		setParameters();
	}

	// ------------------------------------------------------
	/*
	 * The selection changed: update the fields and status, and (if asked) select the rows
	 */
	private void selectionChanged(boolean selectRows) {
		showXRange(startX, endX);
		int count = 0;
		for (double v: values)
			if (v >= startX && v <= endX) count++;
		if (selectRows && xColumn != null) {
			final CyColumn col = xColumn;
			selectRows(row -> {
				Double v = getValue(row, col);
				return v != null && v >= startX && v <= endX;
			});
		}
		setStatus(count+" / "+values.size()+" are between "+NumberFieldFormat.f(startX)+" and "+NumberFieldFormat.f(endX));
	}

	/*
	 * The user typed a new min or max
	 */
	@Override
	protected void fieldsEdited() {
		if (plotPanel.getChart() == null) return;
		double a = xMin.getNumber(), b = xMax.getNumber();
		startX = Math.min(a, b);
		endX = Math.max(a, b);
		hasSelection = true;
		selectionChanged(true);
		plotPanel.repaint();
	}

	// ------------------------------------------------------
	// Mouse handling.  Positions are screen (panel) coordinates.

	private boolean ready(MouseEvent e) {
		return isActive() && plotPanel.getChart() != null && plotPanel.getScreenDataArea().contains(e.getPoint());
	}

	// 0 is outside, 1 = left edge, 2 = middle, 3 = right edge
	private int testHit(double x) {
		if (!hasSelection) return 0;
		double left = plotPanel.valueToX(startX), right = plotPanel.valueToX(endX);
		if (Math.abs(x - left) < SLOP) return 1;
		if (Math.abs(x - right) < SLOP) return 3;
		if (x > left && x < right) return 2;
		return 0;
	}

	private void onMoved(MouseEvent e) {
		if (!ready(e)) {
			plotPanel.setCursor(Cursor.getDefaultCursor());
			if (readout != null) { readout = null; plotPanel.repaint(); }
			return;
		}
		int hit = testHit(e.getX());
		plotPanel.setCursor(Cursor.getPredefinedCursor(hit == 1 || hit == 3 ? Cursor.E_RESIZE_CURSOR :
		                                                hit == 2 ? Cursor.MOVE_CURSOR : Cursor.DEFAULT_CURSOR));
		readout = String.format("%.1f , %.3f", plotPanel.xToValue(e.getX()), plotPanel.yToValue(e.getY()));
		plotPanel.repaint();
	}

	private void onPressed(MouseEvent e) {
		if (!SwingUtilities.isLeftMouseButton(e) || !ready(e)) return;
		int hit = testHit(e.getX());
		if (hit == 1)		drag = Drag.LEFT;
		else if (hit == 3)	drag = Drag.RIGHT;
		else if (hit == 2)	drag = Drag.MOVE;
		else {
			drag = Drag.NEW;
			anchorX = e.getX();
			startX = endX = plotPanel.xToValue(anchorX);
			hasSelection = true;
		}
		lastX = e.getX();
		crossY = plotPanel.yToValue(e.getY());
		plotPanel.repaint();
	}

	private void onDragged(MouseEvent e) {
		if (drag == Drag.NONE || plotPanel.getChart() == null) return;
		Rectangle2D area = plotPanel.getScreenDataArea();
		double x = clamp(e.getX(), area.getMinX(), area.getMaxX());
		double y = clamp(e.getY(), area.getMinY(), area.getMaxY());
		double v = plotPanel.xToValue(x);
		switch (drag) {
			case NEW: {
				double a = plotPanel.xToValue(anchorX);
				startX = Math.min(a, v);
				endX = Math.max(a, v);
				break;
			}
			case LEFT:
				if (v > endX) { startX = endX; endX = v; drag = Drag.RIGHT; }
				else startX = v;
				break;
			case RIGHT:
				if (v < startX) { endX = startX; startX = v; drag = Drag.LEFT; }
				else endX = v;
				break;
			case MOVE: {
				double dx = x - lastX;
				double left = plotPanel.valueToX(startX) + dx, right = plotPanel.valueToX(endX) + dx;
				if (left < area.getMinX()) { right += area.getMinX() - left; left = area.getMinX(); }
				if (right > area.getMaxX()) { left -= right - area.getMaxX(); right = area.getMaxX(); }
				startX = plotPanel.xToValue(left);
				endX = plotPanel.xToValue(right);
				break;
			}
			default:
				break;
		}
		lastX = x;
		crossY = plotPanel.yToValue(y);
		readout = String.format("%.1f - %.1f", startX, endX);
		selectionChanged(isInteractive());
		plotPanel.repaint();
	}

	private void onReleased(MouseEvent e) {
		if (drag == Drag.NONE) return;
		boolean tooSmall = drag == Drag.NEW &&
		                   Math.abs(plotPanel.valueToX(endX) - plotPanel.valueToX(startX)) < MIN_SELECTION;
		drag = Drag.NONE;
		if (tooSmall)
			hasSelection = false;
		else
			selectionChanged(true);
		plotPanel.repaint();
	}

	// ------------------------------------------------------
	/*
	 * Draw the selected range (a translucent band with a cross bar, like an H)
	 * and the position readout
	 */
	@Override
	public void paintOverlay(Graphics2D g, Rectangle2D area) {
		if (hasSelection) {
			double left = clamp(plotPanel.valueToX(startX), area.getMinX(), area.getMaxX());
			double right = clamp(plotPanel.valueToX(endX), area.getMinX(), area.getMaxX());
			g.setColor(new Color(0, 255, 255, 64));
			g.fill(new Rectangle2D.Double(left, area.getMinY(), right - left, area.getHeight()));
			g.setColor(new Color(0, 190, 190, 160));
			g.setStroke(new BasicStroke(2f));
			g.draw(new Line2D.Double(left, area.getMinY(), left, area.getMaxY()));
			g.draw(new Line2D.Double(right, area.getMinY(), right, area.getMaxY()));
			if (!Double.isNaN(crossY)) {
				double y = clamp(plotPanel.valueToY(crossY), area.getMinY(), area.getMaxY());
				g.setStroke(new BasicStroke(4f));
				g.setColor(new Color(0, 190, 190, 100));
				g.draw(new Line2D.Double(left, y, right, y));
			}
		}
		if (readout != null) {
			int w = g.getFontMetrics().stringWidth(readout) + 8;
			drawTextBox(g, area.getMaxX() - w - 4, area.getMinY() + 4, readout);
		}
	}

	/** Number formatting shared with the fields */
	private static final class NumberFieldFormat {
		static String f(double d) { return org.cytoscape.cyChart.internal.view.NumberField.format(d); }
	}
}
