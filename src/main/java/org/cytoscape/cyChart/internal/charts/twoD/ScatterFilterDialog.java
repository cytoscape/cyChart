package org.cytoscape.cyChart.internal.charts.twoD;

import java.awt.Dimension;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

import javax.swing.JDialog;

import org.cytoscape.cyChart.internal.model.CyChart;
import org.cytoscape.cyChart.internal.model.CyChartManager;

public class ScatterFilterDialog extends JDialog implements CyChart {

	private static final long serialVersionUID = 1L;
	private final ScatterChartController currentPanel;
	private final String initialTitle;

	public ScatterFilterDialog(CyChartManager mgr, String title) {
		super(mgr.getOwner());
		initialTitle = title;
		currentPanel = new ScatterChartController(mgr.getRegistrar(), mgr);
		setTitle(title != null ? title : currentPanel.getTitle());
		getContentPane().add(currentPanel);
		setPreferredSize(new Dimension(520, 600));
		setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
		addWindowListener(new WindowAdapter() {
			@Override public void windowClosed(WindowEvent e) { currentPanel.unregister(); }
		});
		pack();
		setLocationRelativeTo(getOwner());
	}

	public String getTitle(String id) 					{ return (id == null) ? initialTitle : null; }
	public ScatterChartController getPanel(String id) 	{ return (id == null) ? currentPanel : null; }
}
