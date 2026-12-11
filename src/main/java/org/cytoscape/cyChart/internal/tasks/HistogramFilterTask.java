package org.cytoscape.cyChart.internal.tasks;

import javax.swing.SwingUtilities;

import org.cytoscape.cyChart.internal.charts.oneD.HistogramFilterDialog;
import org.cytoscape.cyChart.internal.model.CyChartManager;
import org.cytoscape.model.CyColumn;
import org.cytoscape.model.CyNetwork;
import org.cytoscape.model.CyTable;
import org.cytoscape.work.ProvidesTitle;
import org.cytoscape.work.TaskMonitor;
import org.cytoscape.work.Tunable;

public class HistogramFilterTask extends AbstractEmptyObservableTask {
	private String title = "Histogram Plot";

	@Tunable(description = "X Axis Parameter", context= Tunable.NOGUI_CONTEXT)
	
	public String xColumn = "Degree";

	
	@ProvidesTitle
	public String getTitle() {		return title;	}
	final private CyChartManager manager;
	private CyColumn column;

	//----------------------------------------------------
	public HistogramFilterTask(CyChartManager mgr) 	{ 	this(mgr, null);	}	
	
	public HistogramFilterTask(CyChartManager mgr, CyColumn col) {
		manager = mgr;
		column = col;
		if (column == null)
		{
//			CyNetwork net = manager.getCurrentNetwork();
//			if (net == null) return;
			CyTable table = manager.getCurrentTable();  // net.getDefaultNodeTable();
			if (table == null) return;
			column = table.getColumn(xColumn);
			if (column == null)
				column = table.getColumn("EdgeCount");
			if (column == null)
				column = table.getColumn("OutDegree");

		}
	}

	public void run(TaskMonitor monitor) 
	{	
		manager.setXColumn(column);
		monitor.setStatusMessage("Building histogram");
		CyNetwork net = manager.getCurrentNetwork();
		CyTable table = manager.getCurrentTable();
		if (table != null)
			title = table.getTitle();
		else if (net != null)
			title = net.getDefaultNetworkTable().getTitle();
		final String dialogTitle = title;
		SwingUtilities.invokeLater(() -> new HistogramFilterDialog(manager, dialogTitle).setVisible(true));
	}
}
