package org.cytoscape.cyChart.internal.charts;

import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Rectangle2D;

import org.jfree.chart.ChartPanel;
import org.jfree.chart.JFreeChart;
import org.jfree.chart.plot.XYPlot;

/**
 * A JFreeChart panel that draws an overlay (the selection, regression line,
 * position readout) on top of the chart, and converts between screen and
 * data coordinates.  The chart is drawn at the panel's real size (never
 * scaled), so screen coordinates are mouse coordinates.
 */
public class PlotPanel extends ChartPanel {
	private static final long serialVersionUID = 1L;

	public interface Overlay {
		void paintOverlay(Graphics2D g, Rectangle2D dataArea);
	}

	private final Overlay overlay;
	private boolean inactive = false;

	public PlotPanel(JFreeChart chart, Overlay overlay) {
		// chart, size, min/max draw size, buffer, properties, copy, save, print, zoom, tooltips
		super(chart, 500, 400, 10, 10, 10000, 10000, true, false, true, true, true, false, false);
		this.overlay = overlay;
		setDomainZoomable(false);
		setRangeZoomable(false);
		setMouseWheelEnabled(false);
	}

	/** Drags make selections, so never zoom: setChart() turns zooming back on for a zoomable plot */
	@Override
	public void setChart(JFreeChart chart) {
		super.setChart(chart);
		setDomainZoomable(false);
		setRangeZoomable(false);
	}

	/** Grey the chart out while its network isn't the current one */
	public void setInactive(boolean b) {
		inactive = b;
		repaint();
	}

	public XYPlot getXYPlot() {
		return getChart() == null ? null : getChart().getXYPlot();
	}

	@Override
	public void paintComponent(Graphics g) {
		super.paintComponent(g);
		Rectangle2D area = getScreenDataArea();
		if (getChart() == null || area == null || area.isEmpty()) return;
		Graphics2D g2 = (Graphics2D) g.create();
		try {
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
			if (overlay != null)
				overlay.paintOverlay(g2, area);
			if (inactive) {
				g2.setColor(new Color(255, 255, 255, 128));
				g2.fillRect(0, 0, getWidth(), getHeight());
			}
		} finally {
			g2.dispose();
		}
	}

	// ----- coordinate conversion -----

	public double xToValue(double x) {
		XYPlot plot = getXYPlot();
		return plot.getDomainAxis().java2DToValue(x, getScreenDataArea(), plot.getDomainAxisEdge());
	}

	public double yToValue(double y) {
		XYPlot plot = getXYPlot();
		return plot.getRangeAxis().java2DToValue(y, getScreenDataArea(), plot.getRangeAxisEdge());
	}

	public double valueToX(double v) {
		XYPlot plot = getXYPlot();
		return plot.getDomainAxis().valueToJava2D(v, getScreenDataArea(), plot.getDomainAxisEdge());
	}

	public double valueToY(double v) {
		XYPlot plot = getXYPlot();
		return plot.getRangeAxis().valueToJava2D(v, getScreenDataArea(), plot.getRangeAxisEdge());
	}
}
