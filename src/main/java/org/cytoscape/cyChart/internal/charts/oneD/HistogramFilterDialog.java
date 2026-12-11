package org.cytoscape.cyChart.internal.charts.oneD;

import java.awt.Dimension;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

import javax.swing.JDialog;

import org.cytoscape.cyChart.internal.model.CyChart;
import org.cytoscape.cyChart.internal.model.CyChartManager;

public class HistogramFilterDialog extends JDialog implements CyChart {

	private static final long serialVersionUID = 1L;
	private final HistogramChartController currentPanel;

	public HistogramFilterDialog(CyChartManager mgr, String title) {
		super(mgr.getOwner());
		setTitle((title != null) ? title : "CyChart");
		currentPanel = new HistogramChartController(mgr.getRegistrar(), mgr);
		getContentPane().add(currentPanel);
		setPreferredSize(new Dimension(520, 500));
		setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
		addWindowListener(new WindowAdapter() {
			@Override public void windowClosed(WindowEvent e) { currentPanel.unregister(); }
		});
		pack();
		setLocationRelativeTo(getOwner());
	}

	public String getTitle(String id) 					{ return getTitle(); }
	public HistogramChartController getPanel(String id) { return currentPanel; }
}
