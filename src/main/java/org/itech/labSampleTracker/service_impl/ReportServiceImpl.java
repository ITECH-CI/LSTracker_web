package org.itech.labSampleTracker.service_impl;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import org.itech.labSampleTracker.dto.MonthlyMileage;
import org.itech.labSampleTracker.dto.ReportItem;
import org.itech.labSampleTracker.helper.Utils;
import org.itech.labSampleTracker.service.ReportService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.ResourceUtils;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.extern.slf4j.Slf4j;
import net.sf.jasperreports.engine.JREmptyDataSource;
import net.sf.jasperreports.engine.JRException;
import net.sf.jasperreports.engine.JasperExportManager;
import net.sf.jasperreports.engine.JasperFillManager;
import net.sf.jasperreports.engine.JasperPrint;
import net.sf.jasperreports.engine.JasperReport;
import net.sf.jasperreports.engine.util.JRLoader;

@Slf4j
@Service
@Transactional
public class ReportServiceImpl implements ReportService {

	@PersistenceContext
	private EntityManager em;

	@Override
	public byte[] getReportData(ReportItem reportsItems, String reportName) {
		try {
			return JasperExportManager.exportReportToPdf(fill(reportsItems, reportName));
		} catch (JRException | IOException ex) {
			log.error("error building report. ", ex);
			return null;
		}
	}

	/** Rapport rempli : paramètres tirés de {@code ReportItem}, kilométrage par mois compris. */
	public JasperPrint fill(ReportItem reportsItems, String reportName) throws JRException, IOException {
		JasperReport jasperReport = (JasperReport) JRLoader
				.loadObject(ResourceUtils.getURL("classpath:reports/" + reportName).openStream());
		Map<String, Object> parameters = new HashMap<String, Object>();
		parameters.putAll(Utils.objectToMap(reportsItems));
		parameters.put("REPORT_DIR", getClass().getResource("/reports/").toString());
		// Tableau « Kilométrage parcouru par mois » : lignes (objectToMap ne
		// transmet que des textes) et totaux, au format français.
		parameters.put("MILEAGE_BY_MONTH", new net.sf.jasperreports.engine.data.JRBeanCollectionDataSource(
				reportsItems.getMileageByMonth()));
		parameters.put("MILEAGE_TOTAL_KM", MonthlyMileage.format(nz(reportsItems.getMileageTotalKm())));
		parameters.put("MILEAGE_TOTAL_TRIPS", MonthlyMileage.format(nz(reportsItems.getMileageTotalTrips())));
		return JasperFillManager.fillReport(jasperReport, parameters, new JREmptyDataSource());
	}

	private static long nz(Long v) {
		return v == null ? 0L : v;
	}


}
