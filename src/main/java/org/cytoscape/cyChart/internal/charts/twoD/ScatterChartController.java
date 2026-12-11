package org.cytoscape.cyChart.internal.charts.twoD;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;

import javax.swing.SwingUtilities;

import org.cytoscape.cyChart.internal.charts.AbstractChartController;
import org.cytoscape.cyChart.internal.charts.PlotPanel;
import org.cytoscape.cyChart.internal.model.CyChartManager;
import org.cytoscape.cyChart.internal.model.LinearRegression;
import org.cytoscape.cyChart.internal.view.NumberField;
import org.cytoscape.model.CyColumn;
import org.cytoscape.model.CyRow;
import org.cytoscape.service.util.CyServiceRegistrar;
import org.jfree.chart.JFreeChart;
import org.jfree.chart.axis.LogAxis;
import org.jfree.chart.axis.NumberAxis;
import org.jfree.chart.axis.ValueAxis;
import org.jfree.chart.plot.XYPlot;
import org.jfree.chart.renderer.xy.XYDotRenderer;
import org.jfree.data.xy.XYSeries;
import org.jfree.data.xy.XYSeriesCollection;

/*
 * The two dimensional CyChart: a scatter plot of two numeric columns.  Drag a
 * rectangle to select the points (rows) in it; drag inside it to move it, or
 * its edges and corners to resize it.  Alt-drag also shows the rectangle
 * mirrored around x = 0, for volcano plots.
 */
public class ScatterChartController extends AbstractChartController implements PlotPanel.Overlay {
	private static final long serialVersionUID = 1L;
	private static final int DOT_SIZE = 4;
	private static final int SLOP = 6;				// pixels: how close to an edge grabs it
	private static final int MIN_SELECTION = 10;	// pixels: a smaller new rectangle is dropped
	private static final Color FILL = new Color(0, 255, 255, 77);
	private static final Color BORDER = new Color(139, 69, 19);	// saddle brown
	private static final Color REGRESSION_COLOR = new Color(128, 0, 128, 204);

	// which edges a drag moves
	private static final int LEFT = 1, RIGHT = 2, TOP = 4, BOTTOM = 8, INSIDE = 16;

	private enum Drag { NONE, NEW, MOVE, RESIZE }

	private CyColumn xColumn, yColumn;
	private double[] xs = new double[0], ys = new double[0];
	private String chartKey = null;
	private boolean mirror = false;		// show the selection mirrored around x = 0
	private Drag drag = Drag.NONE;
	private int edges;					// for RESIZE
	private double anchorX, anchorY, lastX, lastY;	// screen coordinates

	private double regressionSlope = Double.NaN, regressionIntercept = Double.NaN, regressionR2 = Double.NaN;

	// ------------------------------------------------------
	public ScatterChartController(CyServiceRegistrar reg, CyChartManager mgr) {
		super(reg, true, mgr);
		PlotPanel panel = new PlotPanel(null, this);
		MouseAdapter mouse = new MouseAdapter() {
			@Override public void mouseMoved(MouseEvent e) 		{ onMoved(e); }
			@Override public void mousePressed(MouseEvent e) 	{ onPressed(e); }
			@Override public void mouseDragged(MouseEvent e) 	{ onDragged(e); }
			@Override public void mouseReleased(MouseEvent e) 	{ onReleased(e); }
		};
		panel.addMouseListener(mouse);
		panel.addMouseMotionListener(mouse);
		initialize(panel);
	}

	@Override protected void makeFilter() {
		makeFilter(true);
	}

	// ------------------------------------------------------
	/*
	 * Rebuild the scatter plot for the chosen columns and log settings
	 */
	@Override
	public void setParameters() {
		String x = (String) xAxisChoices.getSelectedItem();
		String y = (String) yAxisChoices.getSelectedItem();
		table = manager.getCurrentTable();
		xColumn = findColumn(x);
		yColumn = findColumn(y);
		if (xColumn == null || yColumn == null) {
			plotPanel.setChart(null);
			chartKey = null;
			hasSelection = false;
			return;
		}
		manager.setXColumn(xColumn);
		manager.setYColumn(yColumn);

		// The points: rows with both values
		int rows = table.getRowCount();
		double[] px = new double[rows], py = new double[rows];
		int n = 0;
		double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE;
		for (CyRow row: table.getAllRows()) {
			Double vx = getValue(row, xColumn), vy = getValue(row, yColumn);
			if (vx == null || vy == null) continue;
			px[n] = vx;
			py[n] = vy;
			minX = Math.min(minX, vx);
			minY = Math.min(minY, vy);
			n++;
		}
		xs = java.util.Arrays.copyOf(px, n);
		ys = java.util.Arrays.copyOf(py, n);
		setLogXAllowed(n > 0 && minX > 0);
		setLogYAllowed(n > 0 && minY > 0);

		String key = x + "\t" + y;
		if (!key.equals(chartKey)) {
			hasSelection = false;
			mirror = false;
			clearRegression();
			regressionSlope = Double.NaN;
		}
		chartKey = key;

		XYSeries series = new XYSeries("", false, true);
		for (int i = 0; i < n; i++)
			series.add(xs[i], ys[i], false);
		XYDotRenderer renderer = new XYDotRenderer();
		renderer.setDotWidth(DOT_SIZE);
		renderer.setDotHeight(DOT_SIZE);
		renderer.setSeriesPaint(0, SERIES_COLOR);

		XYPlot plot = new XYPlot(new XYSeriesCollection(series), axis(x, isXLog), axis(y, isYLog), renderer);
		plot.setBackgroundPaint(new Color(0xFC, 0xFC, 0xFC));
		plot.setDomainGridlinePaint(Color.LIGHT_GRAY);
		plot.setRangeGridlinePaint(Color.LIGHT_GRAY);
		JFreeChart chart = new JFreeChart(null, JFreeChart.DEFAULT_TITLE_FONT, plot, false);
		chart.setBackgroundPaint(getBackground());
		plotPanel.setChart(chart);

		if (curveFit.isSelected())
			computeRegression();
		if (hasSelection)
			selectionChanged(false);
		else {
			org.jfree.data.Range xr = plot.getDomainAxis().getRange(), yr = plot.getRangeAxis().getRange();
			showXRange(xr.getLowerBound(), xr.getUpperBound());
			showYRange(yr.getLowerBound(), yr.getUpperBound());
			setStatus(n+" points");
		}
	}

	private static ValueAxis axis(String label, boolean log) {
		if (log)
			return new LogAxis(label);
		NumberAxis axis = new NumberAxis(label);
		axis.setAutoRangeIncludesZero(false);
		return axis;
	}

	// ------------------------------------------------------
	private boolean inRect(double x, double y) {
		return x >= startX && x <= endX && y >= startY && y <= endY;
	}

	/*
	 * The selection changed: update the fields and status, and (if asked) select the rows
	 */
	private void selectionChanged(boolean selectRows) {
		showXRange(startX, endX);
		showYRange(startY, endY);
		int found = 0;
		for (int i = 0; i < xs.length; i++)
			if (inRect(xs[i], ys[i])) found++;
		if (selectRows && xColumn != null && yColumn != null) {
			final CyColumn xc = xColumn, yc = yColumn;
			selectRows(row -> {
				Double vx = getValue(row, xc), vy = getValue(row, yc);
				return vx != null && vy != null && inRect(vx, vy);
			});
		}
		setStatus(found+" / "+xs.length+" in range X: [ "+NumberField.format(startX)+" - "+NumberField.format(endX)+
		          "] Y: [ "+NumberField.format(startY)+" - "+NumberField.format(endY)+"]");
	}

	@Override
	protected void fieldsEdited() {
		if (plotPanel.getChart() == null) return;
		double x0 = xMin.getNumber(), x1 = xMax.getNumber(), y0 = yMin.getNumber(), y1 = yMax.getNumber();
		startX = Math.min(x0, x1); endX = Math.max(x0, x1);
		startY = Math.min(y0, y1); endY = Math.max(y0, y1);
		hasSelection = true;
		selectionChanged(true);
		plotPanel.repaint();
	}

	// ------------------------------------------------------
	// Regression

	@Override
	protected void regression(boolean visible) {
		if (visible)
			computeRegression();
		else
			regressionSlope = regressionIntercept = regressionR2 = Double.NaN;
		plotPanel.repaint();
	}

	private void computeRegression() {
		if (xs.length < 2) return;
		LinearRegression lr = new LinearRegression(xs, ys);
		regressionSlope = lr.slope();
		regressionIntercept = lr.intercept();
		regressionR2 = lr.R2();
	}

	// ------------------------------------------------------
	// Mouse handling.  Positions are screen (panel) coordinates.

	/** The selection on screen (y grows down) */
	private Rectangle2D selectionOnScreen() {
		double x0 = plotPanel.valueToX(startX), x1 = plotPanel.valueToX(endX);
		double y0 = plotPanel.valueToY(endY), y1 = plotPanel.valueToY(startY);
		return new Rectangle2D.Double(Math.min(x0, x1), Math.min(y0, y1), Math.abs(x1 - x0), Math.abs(y1 - y0));
	}

	/** Set the selection from a rectangle on screen */
	private void setSelection(double left, double top, double right, double bottom) {
		double a = plotPanel.xToValue(left), b = plotPanel.xToValue(right);
		double c = plotPanel.yToValue(bottom), d = plotPanel.yToValue(top);
		startX = Math.min(a, b); endX = Math.max(a, b);
		startY = Math.min(c, d); endY = Math.max(c, d);
	}

	/** Which edges of the selection the point is on (or INSIDE it, or 0) */
	private int hitTest(double x, double y) {
		if (!hasSelection) return 0;
		Rectangle2D r = selectionOnScreen();
		Rectangle2D grab = new Rectangle2D.Double(r.getX() - SLOP, r.getY() - SLOP, r.getWidth() + 2*SLOP, r.getHeight() + 2*SLOP);
		if (!grab.contains(x, y)) return 0;
		int hit = 0;
		if (Math.abs(x - r.getMinX()) < SLOP) hit |= LEFT;
		else if (Math.abs(x - r.getMaxX()) < SLOP) hit |= RIGHT;
		if (Math.abs(y - r.getMinY()) < SLOP) hit |= TOP;
		else if (Math.abs(y - r.getMaxY()) < SLOP) hit |= BOTTOM;
		return hit == 0 ? INSIDE : hit;
	}

	private static int cursorFor(int hit) {
		switch (hit) {
			case LEFT|TOP:		return Cursor.NW_RESIZE_CURSOR;
			case RIGHT|TOP:		return Cursor.NE_RESIZE_CURSOR;
			case LEFT|BOTTOM:	return Cursor.SW_RESIZE_CURSOR;
			case RIGHT|BOTTOM:	return Cursor.SE_RESIZE_CURSOR;
			case LEFT:			return Cursor.W_RESIZE_CURSOR;
			case RIGHT:			return Cursor.E_RESIZE_CURSOR;
			case TOP:			return Cursor.N_RESIZE_CURSOR;
			case BOTTOM:		return Cursor.S_RESIZE_CURSOR;
			case INSIDE:		return Cursor.MOVE_CURSOR;
			default:			return Cursor.DEFAULT_CURSOR;
		}
	}

	private void onMoved(MouseEvent e) {
		int hit = isActive() && plotPanel.getChart() != null ? hitTest(e.getX(), e.getY()) : 0;
		plotPanel.setCursor(Cursor.getPredefinedCursor(cursorFor(hit)));
	}

	private void onPressed(MouseEvent e) {
		if (!SwingUtilities.isLeftMouseButton(e) || !isActive() || plotPanel.getChart() == null) return;
		int hit = hitTest(e.getX(), e.getY());
		if (hit == INSIDE) {
			drag = Drag.MOVE;
		} else if (hit != 0) {
			drag = Drag.RESIZE;
			edges = hit;
		} else if (plotPanel.getScreenDataArea().contains(e.getPoint())) {
			drag = Drag.NEW;
			anchorX = e.getX();
			anchorY = e.getY();
			mirror = false;
			hasSelection = false;
		} else
			return;
		lastX = e.getX();
		lastY = e.getY();
	}

	private void onDragged(MouseEvent e) {
		if (drag == Drag.NONE || plotPanel.getChart() == null) return;
		Rectangle2D area = plotPanel.getScreenDataArea();
		double x = clamp(e.getX(), area.getMinX(), area.getMaxX());
		double y = clamp(e.getY(), area.getMinY(), area.getMaxY());
		mirror = e.isAltDown();
		switch (drag) {
			case NEW:
				setSelection(Math.min(anchorX, x), Math.min(anchorY, y), Math.max(anchorX, x), Math.max(anchorY, y));
				hasSelection = true;
				break;
			case MOVE: {
				Rectangle2D r = selectionOnScreen();
				double dx = clamp(x - lastX, area.getMinX() - r.getMinX(), area.getMaxX() - r.getMaxX());
				double dy = clamp(y - lastY, area.getMinY() - r.getMinY(), area.getMaxY() - r.getMaxY());
				setSelection(r.getMinX() + dx, r.getMinY() + dy, r.getMaxX() + dx, r.getMaxY() + dy);
				break;
			}
			case RESIZE: {
				Rectangle2D r = selectionOnScreen();
				double left = r.getMinX(), right = r.getMaxX(), top = r.getMinY(), bottom = r.getMaxY();
				if ((edges & LEFT) != 0) left = x;
				if ((edges & RIGHT) != 0) right = x;
				if ((edges & TOP) != 0) top = y;
				if ((edges & BOTTOM) != 0) bottom = y;
				// dragged an edge past the opposite one: now it's the other edge
				if (left > right) { double t = left; left = right; right = t; edges ^= LEFT|RIGHT; }
				if (top > bottom) { double t = top; top = bottom; bottom = t; edges ^= TOP|BOTTOM; }
				setSelection(left, top, right, bottom);
				break;
			}
			default:
				break;
		}
		lastX = x;
		lastY = y;
		selectionChanged(isInteractive());
		plotPanel.repaint();
	}

	private void onReleased(MouseEvent e) {
		if (drag == Drag.NONE) return;
		Drag was = drag;
		drag = Drag.NONE;
		if (was == Drag.NEW) {
			Rectangle2D r = hasSelection ? selectionOnScreen() : null;
			if (r == null || r.getWidth() < MIN_SELECTION || r.getHeight() < MIN_SELECTION) {
				// a click (or a tiny drag): clear the selection
				hasSelection = false;
				mirror = false;
				selectRows(row -> false);
				setStatus("0 / "+xs.length);
				plotPanel.repaint();
				return;
			}
		}
		selectionChanged(true);
		plotPanel.repaint();
	}

	// ------------------------------------------------------
	/*
	 * Draw the selection rectangle (and its mirror) and the regression line
	 */
	@Override
	public void paintOverlay(Graphics2D g, Rectangle2D area) {
		java.awt.Shape oldClip = g.getClip();
		g.clip(area);
		if (hasSelection) {
			Rectangle2D r = selectionOnScreen();
			paintRect(g, r);
			if (mirror) {
				org.jfree.data.Range xr = plotPanel.getXYPlot().getDomainAxis().getRange();
				boolean spans0 = startX < 0 && endX > 0;
				if (!isXLog && xr.getLowerBound() < 0 && xr.getUpperBound() > 0 && !spans0) {
					double a = plotPanel.valueToX(-endX), b = plotPanel.valueToX(-startX);
					paintRect(g, new Rectangle2D.Double(Math.min(a, b), r.getY(), Math.abs(b - a), r.getHeight()));
				}
			}
		}
		if (!Double.isNaN(regressionSlope))
			paintRegression(g, area);
		g.setClip(oldClip);
	}

	private void paintRect(Graphics2D g, Rectangle2D r) {
		g.setColor(FILL);
		g.fill(r);
		g.setColor(BORDER);
		g.setStroke(new BasicStroke(2f));
		g.draw(r);
	}

	private void paintRegression(Graphics2D g, Rectangle2D area) {
		// Sample the line across the plot, so it's right on log axes too
		Path2D path = new Path2D.Double();
		int steps = 100;
		double endPx = Double.NaN, endPy = Double.NaN;
		for (int i = 0; i <= steps; i++) {
			double sx = area.getMinX() + area.getWidth() * i / steps;
			double vx = plotPanel.xToValue(sx);
			double sy = plotPanel.valueToY(regressionSlope * vx + regressionIntercept);
			if (Double.isNaN(sy) || Double.isInfinite(sy)) continue;
			if (path.getCurrentPoint() == null) path.moveTo(sx, sy);
			else path.lineTo(sx, sy);
			if (area.contains(sx, sy)) { endPx = sx; endPy = sy; }
		}
		g.setColor(REGRESSION_COLOR);
		g.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		g.draw(path);

		String[] lines = { String.format("m=%.2f, b=%.2f", regressionSlope, regressionIntercept),
		                   String.format("R²=%.4f", regressionR2) };
		int w = Math.max(g.getFontMetrics().stringWidth(lines[0]), g.getFontMetrics().stringWidth(lines[1])) + 8;
		int h = g.getFontMetrics().getHeight() * 2 + 4;
		double lx = Double.isNaN(endPx) ? area.getMaxX() - w - 4 : endPx - w - 10;
		double ly = Double.isNaN(endPy) ? area.getMinY() + 4 : endPy + (regressionSlope > 0 ? 50 : -50 - h);
		drawTextBox(g, clamp(lx, area.getMinX() + 4, area.getMaxX() - w - 4),
		               clamp(ly, area.getMinY() + 4, area.getMaxY() - h - 4), lines);
	}
}
