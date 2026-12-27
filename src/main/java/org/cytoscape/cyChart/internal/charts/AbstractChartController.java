package org.cytoscape.cyChart.internal.charts;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.function.Predicate;

import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import org.apache.log4j.Logger;
import org.cytoscape.application.CyApplicationManager;
import org.cytoscape.application.CyUserLog;
import org.cytoscape.application.events.SetCurrentNetworkEvent;
import org.cytoscape.application.events.SetCurrentNetworkListener;
import org.cytoscape.application.swing.CySwingApplication;
import org.cytoscape.application.swing.CytoPanel;
import org.cytoscape.application.swing.CytoPanelName;
import org.cytoscape.cyChart.internal.FilterBuilder;
import org.cytoscape.cyChart.internal.model.CyChartManager;
import org.cytoscape.cyChart.internal.model.Range;
import org.cytoscape.cyChart.internal.view.NumberField;
import org.cytoscape.model.CyColumn;
import org.cytoscape.model.CyNetwork;
import org.cytoscape.model.CyRow;
import org.cytoscape.model.CyTable;
import org.cytoscape.service.util.CyServiceRegistrar;
import org.cytoscape.util.swing.FileChooserFilter;
import org.cytoscape.util.swing.FileUtil;

/*
 * The parent class of the histogram and scatter charts.  It builds the panel:
 * a header (Create Filter, Export Image, Interactive, Regression), the chart,
 * and a footer (column choice, Log and min/max fields for each axis, and a
 * status line).  The chart is only live while the network it was opened for
 * is the current one.
 */
abstract public class AbstractChartController extends JPanel implements SetCurrentNetworkListener {
	private static final long serialVersionUID = 1L;
	protected static final Logger logger = Logger.getLogger(CyUserLog.NAME);
	protected static final Color SERIES_COLOR = new Color(0xf3, 0x62, 0x2d);
	protected static final Color SELECTION_COLOR = Color.CYAN;

	protected final CyServiceRegistrar registrar;
	protected final CyChartManager manager;
	protected final boolean is2D;
	protected CyNetwork myNetwork;		// the network that created us: we're only enabled when it's current
	protected CyTable table;

	protected final JComboBox<String> xAxisChoices = new JComboBox<>();
	protected final JComboBox<String> yAxisChoices = new JComboBox<>();
	protected final JCheckBox logXTransform = new JCheckBox("Log");
	protected final JCheckBox logYTransform = new JCheckBox("Log");
	protected final JCheckBox interactive = new JCheckBox("Interactive");
	protected final JCheckBox curveFit = new JCheckBox("Regression");
	protected final JButton makeFilter = new JButton("Create Filter");
	protected final JButton copyImage = new JButton("Export Image...");
	protected final NumberField xMin = new NumberField(v -> fieldsEdited());
	protected final NumberField xMax = new NumberField(v -> fieldsEdited());
	protected final NumberField yMin = new NumberField(v -> fieldsEdited());
	protected final NumberField yMax = new NumberField(v -> fieldsEdited());
	protected final JLabel statusLabel = new JLabel(" ");
	private final JLabel inactiveLabel = new JLabel();
	private final JPanel header, footer;

	protected PlotPanel plotPanel;		// set by the subclass

	protected boolean isXLog = false, isYLog = false;
	protected boolean logXAllowed = true, logYAllowed = true;
	private boolean active = true;
	private boolean updating = false;	// suppress listeners while we change the controls

	// The selection, in data coordinates
	protected boolean hasSelection = false;
	protected double startX, endX, startY, endY;

	//-------------------------------------------------------------
	public AbstractChartController(CyServiceRegistrar reg, boolean is2D, CyChartManager mgr) {
		super(new BorderLayout());
		this.registrar = reg;
		this.manager = mgr;
		this.is2D = is2D;
		this.table = manager.getCurrentTable();
		CyApplicationManager appManager = registrar.getService(CyApplicationManager.class);
		this.myNetwork = appManager == null ? null : appManager.getCurrentNetwork();

		header = makeHeader();
		footer = makeFooter();
		inactiveLabel.setForeground(Color.RED.darker());
		inactiveLabel.setHorizontalAlignment(JLabel.CENTER);
		inactiveLabel.setVisible(false);

		JPanel top = new JPanel(new BorderLayout());
		top.add(header, BorderLayout.NORTH);
		top.add(inactiveLabel, BorderLayout.SOUTH);
		add(top, BorderLayout.NORTH);
		add(footer, BorderLayout.SOUTH);
	}

	/** Called by the subclass constructor once it's ready: fill in the controls and draw */
	protected void initialize(PlotPanel panel) {
		plotPanel = panel;
		add(plotPanel, BorderLayout.CENTER);

		updating = true;
		populateColumnChoices();
		CyColumn xColumn = manager.getXColumn();
		CyColumn yColumn = manager.getYColumn();
		if (xColumn != null && contains(xAxisChoices, xColumn.getName()))
			xAxisChoices.setSelectedItem(xColumn.getName());
		else if (xAxisChoices.getItemCount() > 0)
			xAxisChoices.setSelectedIndex(0);
		if (yColumn != null && contains(yAxisChoices, yColumn.getName()))
			yAxisChoices.setSelectedItem(yColumn.getName());
		else if (yAxisChoices.getItemCount() > 1) {
			yAxisChoices.setSelectedIndex(1);
			manager.setYColumnName((String) yAxisChoices.getSelectedItem());
		} else if (yAxisChoices.getItemCount() > 0)
			yAxisChoices.setSelectedIndex(0);
		updating = false;

		if (xAxisChoices.getItemCount() == 0)
			setStatus("There are no numeric columns in "+(table == null ? "the current table" : table.getTitle()));
		setParameters();
		registrar.registerService(this, SetCurrentNetworkListener.class, new Properties());
	}

	/** Stop listening; call when the window closes */
	public void unregister() {
		registrar.unregisterService(this, SetCurrentNetworkListener.class);
	}

	//-------------------------------------------------------------
	/** Rebuild the chart for the current column choices and options */
	abstract public void setParameters();
	/** Show or hide the regression */
	abstract protected void regression(boolean visible);
	/** The user typed a new min or max: move the selection there */
	abstract protected void fieldsEdited();
	/** Respond to the Create Filter button */
	abstract protected void makeFilter();

	//-------------------------------------------------------------
	private JPanel makeHeader() {
		makeFilter.addActionListener(e -> makeFilter());
		copyImage.addActionListener(e -> snapshot());
		curveFit.addActionListener(e -> { if (!updating) regression(curveFit.isSelected()); });
		JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
		p.add(makeFilter);
		p.add(copyImage);
		p.add(interactive);
		p.add(curveFit);
		return p;
	}

	private JPanel makeFooter() {
		xAxisChoices.addActionListener(e -> { if (!updating) setParameters(); });
		yAxisChoices.addActionListener(e -> { if (!updating) setParameters(); });
		logXTransform.addActionListener(e -> { if (!updating) { isXLog = logXTransform.isSelected(); setParameters(); } });
		logYTransform.addActionListener(e -> { if (!updating) { isYLog = logYTransform.isSelected(); setParameters(); } });

		JPanel bottom = new JPanel();
		bottom.setLayout(new BoxLayout(bottom, BoxLayout.Y_AXIS));
		bottom.setBorder(BorderFactory.createEmptyBorder(2, 10, 2, 10));
		bottom.add(makeNumberRangeLine(xAxisChoices, logXTransform, xMin, xMax));
		if (is2D)
			bottom.add(makeNumberRangeLine(yAxisChoices, logYTransform, yMin, yMax));
		JPanel status = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 2));
		status.add(statusLabel);
		bottom.add(status);
		return bottom;
	}

	private JPanel makeNumberRangeLine(JComboBox<String> choices, JCheckBox log, NumberField minFld, NumberField maxFld) {
		JPanel line = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 1));
		choices.setPrototypeDisplayValue("XXXXXXXXXXXXXXXXXXXX");
		line.add(choices);
		line.add(log);
		line.add(smallLabel("Min:"));
		line.add(minFld);
		line.add(smallLabel("Max:"));
		line.add(maxFld);
		return line;
	}

	private static JLabel smallLabel(String s) {
		JLabel l = new JLabel(s);
		l.setFont(l.getFont().deriveFont(Font.PLAIN, 10f));
		return l;
	}

	//-------------------------------------------------------------
	@Override
	public void handleEvent(SetCurrentNetworkEvent e) {
		CyNetwork currentNet = e.getNetwork();
		SwingUtilities.invokeLater(() -> setActive(currentNet));
	}

	private void setActive(CyNetwork currentNet) {
		active = currentNet != null && currentNet == myNetwork;
		if (active) {
			inactiveLabel.setVisible(false);
		} else {
			String s = "This window is disabled because no network is active.";
			if (currentNet != null) {
				String title = networkName(currentNet);
				s = "This window is disabled because "+title+" is not the active network.";
			}
			inactiveLabel.setText(s);
			inactiveLabel.setVisible(true);
		}
		setEnabledRecursively(header, active);
		setEnabledRecursively(footer, active);
		logXTransform.setEnabled(active && logXAllowed);
		logYTransform.setEnabled(active && logYAllowed);
		if (plotPanel != null)
			plotPanel.setInactive(!active);
	}

	public boolean isActive() { return active; }

	private static String networkName(CyNetwork net) {
		String name = net.getRow(net).get(CyNetwork.NAME, String.class);
		return name == null ? "this" : name;
	}

	private static void setEnabledRecursively(Container c, boolean enabled) {
		for (Component child: c.getComponents()) {
			child.setEnabled(enabled);
			if (child instanceof Container)
				setEnabledRecursively((Container) child, enabled);
		}
	}

	//-------------------------------------------------------------
	public String getTitle() {
		CyTable t = manager.getCurrentTable();
		if (t != null)
			return t.getTitle();
		if (myNetwork != null && myNetwork.getDefaultNetworkTable() != null)
			return myNetwork.getDefaultNetworkTable().getTitle();
		return "Untitled";
	}

	public boolean isInteractive() 	{ return interactive.isSelected(); }
	public boolean isXLog()			{ return isXLog; }
	public boolean isYLog()			{ return isYLog; }

	/** Set a control without triggering its listener */
	protected void quietly(Runnable r) {
		boolean was = updating;
		updating = true;
		try {
			r.run();
		} finally {
			updating = was;
		}
	}

	protected void setLogXAllowed(boolean allowed) {
		logXAllowed = allowed;
		logXTransform.setEnabled(active && allowed);
		if (!allowed && isXLog) {
			isXLog = false;
			quietly(() -> logXTransform.setSelected(false));
		}
	}

	protected void setLogYAllowed(boolean allowed) {
		logYAllowed = allowed;
		logYTransform.setEnabled(active && allowed);
		if (!allowed && isYLog) {
			isYLog = false;
			quietly(() -> logYTransform.setSelected(false));
		}
	}

	protected void clearRegression() {
		quietly(() -> curveFit.setSelected(false));
	}

	//-------------------------------------------------------------
	/*
	 * Build a filter (Select panel) from the selection.
	 */
	protected void makeFilter(boolean twoD) {
		String x = (String) xAxisChoices.getSelectedItem();
		if (x == null) return;
		Range xRange = hasSelection ? new Range(startX, endX) : getXAxisRange();
		boolean isEdges = myNetwork != null && table == myNetwork.getDefaultEdgeTable();
		FilterBuilder builder;
		if (twoD) {
			String y = (String) yAxisChoices.getSelectedItem();
			if (y == null) return;
			Range yRange = hasSelection ? new Range(startY, endY) : getYAxisRange();
			builder = new FilterBuilder(x, xRange, y, yRange, isEdges);
			builder.makeCompositeFilter(registrar);
		} else {
			builder = new FilterBuilder(x, xRange, isEdges);
			builder.makeSingleFilter(registrar);
		}
		selectFilterPanel();
	}

	/*
	 * After creating a filter, bring that panel up in the tabs
	 */
	protected void selectFilterPanel() {
		CySwingApplication desktopApp = registrar.getService(CySwingApplication.class);
		if (desktopApp == null) return;
		CytoPanel cytoPanelWest = desktopApp.getCytoPanel(CytoPanelName.WEST);
		if (cytoPanelWest == null) return;
		int index = cytoPanelWest.indexOfComponent("org.cytoscape.Filter");
		if (index >= 0)
			cytoPanelWest.setSelectedIndex(index);
	}

	protected Range getXAxisRange() {
		org.jfree.data.Range r = plotPanel.getXYPlot().getDomainAxis().getRange();
		return new Range(r.getLowerBound(), r.getUpperBound());
	}

	protected Range getYAxisRange() {
		org.jfree.data.Range r = plotPanel.getXYPlot().getRangeAxis().getRange();
		return new Range(r.getLowerBound(), r.getUpperBound());
	}

	//-------------------------------------------------------------
	/*
	 * Save the chart, with the status line under it, as a PNG
	 */
	private void snapshot() {
		if (plotPanel == null || plotPanel.getChart() == null) return;
		FileUtil fileUtil = registrar.getService(FileUtil.class);
		File file = fileUtil.getFile(this, "Export Image", FileUtil.SAVE,
		                             Collections.singletonList(new FileChooserFilter("PNG image", "png")));
		if (file == null) return;
		if (!file.getName().toLowerCase().endsWith(".png"))
			file = new File(file.getParentFile(), file.getName()+".png");

		int pad = 10;
		int w = plotPanel.getWidth(), h = plotPanel.getHeight();
		String status = statusLabel.getText();
		boolean hasStatus = status != null && !status.isBlank();
		int statusHeight = hasStatus ? statusLabel.getPreferredSize().height + 6 : 0;
		BufferedImage image = new BufferedImage(w + 2*pad, h + statusHeight + 2*pad, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = image.createGraphics();
		try {
			g.setColor(Color.WHITE);
			g.fillRect(0, 0, image.getWidth(), image.getHeight());
			g.translate(pad, pad);
			plotPanel.paint(g);
			if (hasStatus) {
				g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
				g.setColor(Color.BLACK);
				g.setFont(statusLabel.getFont());
				g.drawString(status, 4, h + g.getFontMetrics().getAscent() + 3);
			}
		} finally {
			g.dispose();
		}
		try {
			ImageIO.write(image, "png", file);
		} catch (IOException ex) {
			logger.error("CyChart: unable to write "+file+": "+ex.getMessage(), ex);
			JOptionPane.showMessageDialog(this, "Unable to write "+file+":\n"+ex.getMessage(),
			                              "Export Image", JOptionPane.ERROR_MESSAGE);
		}
	}

	//-------------------------------------------------------------
	/*
	 * Go thru the table columns and collect the numerics
	 */
	protected void populateColumnChoices() {
		xAxisChoices.removeAllItems();
		yAxisChoices.removeAllItems();
		if (table == null) return;
		for (CyColumn col : table.getColumns()) {
			if (!isNumericColumn(col)) continue;
			xAxisChoices.addItem(col.getName());
			yAxisChoices.addItem(col.getName());
		}
	}

	private static boolean contains(JComboBox<String> box, String item) {
		for (int i = 0; i < box.getItemCount(); i++)
			if (box.getItemAt(i).equals(item))
				return true;
		return false;
	}

	protected CyColumn findColumn(String name) {
		if (name == null || table == null) return null;
		return table.getColumn(name);
	}

	protected static boolean isNumericColumn(CyColumn col) {
		Class<?> t = col.getType();
		return t == Double.class || t == Integer.class || t == Long.class;
	}

	protected static boolean isIntegerColumn(CyColumn col) {
		Class<?> t = col.getType();
		return t == Integer.class || t == Long.class;
	}

	/** The column's value in this row as a double, or null if it has none */
	protected static Double getValue(CyRow row, CyColumn col) {
		Object v = row.getRaw(col.getName());
		if (v instanceof Number) {
			double d = ((Number) v).doubleValue();
			return Double.isNaN(d) || Double.isInfinite(d) ? null : d;
		}
		return null;
	}

	protected List<Double> getColumnValues(CyColumn col) {
		List<Double> values = new ArrayList<>();
		for (CyRow row: table.getAllRows()) {
			Double d = getValue(row, col);
			if (d != null) values.add(d);
		}
		return values;
	}

	/** Select the rows that pass the test and deselect the rest.  Returns the number selected */
	protected int selectRows(Predicate<CyRow> test) {
		if (table == null || table.getColumn(CyNetwork.SELECTED) == null) return 0;
		int count = 0;
		for (CyRow row : table.getAllRows()) {
			boolean selected = test.test(row);
			Boolean was = row.get(CyNetwork.SELECTED, Boolean.class);
			if (was == null || was != selected)
				row.set(CyNetwork.SELECTED, selected);
			if (selected) count++;
		}
		return count;
	}

	//-------------------------------------------------------------
	public void setStatus(String s) {
		statusLabel.setText(s == null || s.isEmpty() ? " " : s);
	}

	protected void showXRange(double min, double max) {
		xMin.setNumber(min);
		xMax.setNumber(max);
	}

	protected void showYRange(double min, double max) {
		yMin.setNumber(min);
		yMax.setNumber(max);
	}

	/** Draw lines of text in a translucent box; (x, y) is the box's top-left corner */
	protected static void drawTextBox(Graphics2D g, double x, double y, String... lines) {
		java.awt.FontMetrics fm = g.getFontMetrics();
		int w = 0;
		for (String l: lines) w = Math.max(w, fm.stringWidth(l));
		int lineHeight = fm.getHeight();
		int h = lineHeight * lines.length;
		g.setColor(new Color(255, 255, 255, 200));
		g.fillRect((int) x, (int) y, w + 8, h + 4);
		g.setColor(Color.DARK_GRAY);
		for (int i = 0; i < lines.length; i++)
			g.drawString(lines[i], (int) x + 4, (int) y + 2 + fm.getAscent() + i * lineHeight);
	}

	protected static double clamp(double v, double min, double max) {
		return Math.max(min, Math.min(max, v));
	}
}
