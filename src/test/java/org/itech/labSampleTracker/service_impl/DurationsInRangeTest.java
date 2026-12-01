package org.itech.labSampleTracker.service_impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.itech.labSampleTracker.dao.DashboardAdvancedRepository;
import org.itech.labSampleTracker.dao.DashboardNativeRepository;
import org.itech.labSampleTracker.dao.ReportJdbcRepository;
import org.itech.labSampleTracker.dao.TatSql;
import org.itech.labSampleTracker.dto.DashboardFilter;
import org.itech.labSampleTracker.testsupport.PostgresSchema;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Un échantillon dont une date d'étape précède le 1er janvier 2024 ou
 * dépasse demain reste compté dans les volumes mais sort de toutes les
 * durées.
 *
 * <p>Un même district, type CV, même laboratoire :
 * <ul>
 * <li>A : parcours complet d'octobre 2026, TAT de 10 jours ;</li>
 * <li>B : collecté en octobre 2026, résultat remis en « 0026 » (année mal
 * saisie) ;</li>
 * <li>C : collecté en octobre 2026, déposé en « 0026 », accepté ;</li>
 * <li>D : collecté en « 0024 », résultat remis en 2024 (visible sans date
 * de début de période) ;</li>
 * <li>E : parcours complet de juin 2024, TAT de 10 jours ;</li>
 * <li>F : résultat sur site en septembre 2026 sans date de remise (dossier
 * terminé sans sa date de fin, dates toutes postérieures à 2024) ;</li>
 * <li>G : collecté en octobre 2026, résultat remis en « 2824 » (année mal
 * saisie, dans le futur).</li>
 * </ul>
 * Sans le garde-fou, la médiane du TAT de A et B serait d'environ −365 000
 * jours, celle de D et E d'environ +365 000, celle de A et G d'environ
 * +290 000.
 */
@Testcontainers(disabledWithoutDocker = true)
class DurationsInRangeTest {

	@Container
	static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:14");

	private static final LocalDate START = LocalDate.of(2026, 10, 1), END = LocalDate.of(2026, 10, 31);

	private static NamedParameterJdbcTemplate jdbc;
	private static DashboardAdvancedRepository dashboard;
	private static DashboardNativeRepository steps;
	private static ReportJdbcRepository reports;
	private static ConsistencyCheckService checks;
	private static int district, sampleA, sampleB, sampleC, sampleD, sampleF, sampleG;

	@BeforeAll
	static void schemaAndData() throws Exception {
		jdbc = PostgresSchema.create(PG);
		dashboard = new DashboardAdvancedRepository(jdbc);
		steps = new DashboardNativeRepository(jdbc);
		reports = new ReportJdbcRepository(jdbc);
		checks = new ConsistencyCheckService(dashboard, new DashboardServiceImpl(steps), reports);

		district = id("SELECT min(id) FROM district");
		int site = id("INSERT INTO site (name, dhis_code, district_id) VALUES ('Site A', 'S-A', " + district
				+ ") RETURNING id");
		int lab = id("INSERT INTO lab (lab_name, lab_type, created_at) VALUES ('Labo A', 'DISTRICT', now()) "
				+ "RETURNING id");
		int user = id("SELECT id FROM app_user WHERE login = 'admin'");
		int retrieving = id("INSERT INTO sample_retrieving (app_user_id, site_id, entered_date, sample_retrieve_date) "
				+ "VALUES (" + user + ", " + site + ", now(), now()) RETURNING id");

		// collecte, dépôt, acceptation, fin d'analyse, validation, récupération, remise
		sampleA = sample(retrieving, lab, "RESULT_ON_SITE", "2026-10-05 08:00", "2026-10-06 08:00",
				"2026-10-07 08:00", "2026-10-09 08:00", "2026-10-10 08:00", "2026-10-11 08:00", "2026-10-15 08:00");
		sampleB = sample(retrieving, lab, "RESULT_ON_SITE", "2026-10-06 08:00", "2026-10-09 08:00",
				"2026-10-10 08:00", "2026-10-12 08:00", "2026-10-20 08:00", "2026-10-21 08:00", "0026-10-22 08:00");
		sampleC = sample(retrieving, lab, "ACCEPTED_AT_DISTRICT_LAB", "2026-10-07 08:00", "0026-10-08 08:00",
				"2026-10-09 08:00", null, null, null, null);
		sampleD = sample(retrieving, lab, "RESULT_ON_SITE", "0024-06-10 08:00", "2024-06-11 08:00",
				"2024-06-12 08:00", "2024-06-14 08:00", "2024-06-15 08:00", "2024-06-16 08:00", "2024-07-16 08:00");
		sample(retrieving, lab, "RESULT_ON_SITE", "2024-06-10 08:00", "2024-06-11 08:00", "2024-06-12 08:00",
				"2024-06-14 08:00", "2024-06-15 08:00", "2024-06-16 08:00", "2024-06-20 08:00");
		sampleF = sample(retrieving, lab, "RESULT_ON_SITE", "2026-09-08 08:00", "2026-09-09 08:00",
				"2026-09-10 08:00", "2026-09-12 08:00", "2026-09-13 08:00", "2026-09-14 08:00", null);
		sampleG = sample(retrieving, lab, "RESULT_ON_SITE", "2026-10-08 08:00", "2026-10-09 08:00",
				"2026-10-10 08:00", "2026-10-12 08:00", "2026-10-13 08:00", "2026-10-14 08:00", "2824-10-18 08:00");
	}

	private static int id(String sql) {
		return jdbc.queryForObject(sql, Map.of(), Integer.class);
	}

	private static String ts(String v) {
		return v == null ? "NULL" : "TIMESTAMP '" + v + "'";
	}

	private static int sample(int retrieving, int lab, String status, String collected, String deposited,
			String accepted, String analysed, String released, String resultCollected, String delivered) {
		return id("INSERT INTO sample (patient_identifier, created_at, lastupdated_at, sample_status_id, "
				+ "sample_type_id, sample_retrieving_id, reference_lab_id, destination_lab_id, collection_date, pickup_date, "
				+ "deliver_at_lab_date, accepted_at_lab_date, analysis_completed_date, analysis_released_date, "
				+ "result_collection_date, result_delivery_date) VALUES ('P', now(), now(), "
				+ "(SELECT id FROM sample_status WHERE status = '" + status + "'), "
				+ "(SELECT id FROM sample_type WHERE name = 'CV'), " + retrieving + ", " + lab + ", " + lab + ", "
				+ ts(collected) + ", " + ts(collected) + ", " + ts(deposited) + ", " + ts(accepted) + ", " + ts(analysed) + ", "
				+ ts(released) + ", " + ts(resultCollected) + ", " + ts(delivered) + ") RETURNING id");
	}

	private static DashboardFilter period() {
		return new DashboardFilter(START, END, null, null, null, null, null, null, null);
	}

	private static double dbl(Object v) {
		return ((Number) v).doubleValue();
	}

	@Test
	void leTatDuTableauDeBordIgnoreLesDatesHorsPlage() {
		Map<String, Object> funnel = dashboard.funnel(period());
		assertEquals(4, ((Number) funnel.get("total")).intValue(), "A, B, C et G restent comptés");
		assertEquals(0, new BigDecimal("10.0").compareTo((BigDecimal) funnel.get("tat_avg_days")));
	}

	@Test
	void laRepartitionSansDateDeDebutIgnoreLaCollecteEn0024() {
		Map<String, Object> row = dashboard.statsByDistrict(new DashboardFilter(null, LocalDate.of(2024, 12, 31),
				null, null, null, null, null, null, null)).stream().filter(r -> ((Number) r.get("district_id")).intValue() == district)
				.findFirst().orElseThrow();
		assertEquals(2, ((Number) row.get("total")).intValue(), "D reste compté");
		assertEquals(2, ((Number) row.get("delivered")).intValue());
		assertEquals(10.0, dbl(row.get("tat_avg_days")));
	}

	@Test
	void leRapportPdfIgnoreLesDatesHorsPlage() {
		List<Map<String, Object>> rows = reports.tatMedianDaysByType(period(), null);
		assertEquals(1, rows.size());
		assertEquals(10.0, dbl(rows.get(0).get("median_days")));
	}

	@Test
	void lesDureesParEtapeNeRetiennentQueA() {
		List<Map<String, Object>> medians = steps.stepMedians(period());
		assertEquals(6, medians.size());
		for (Map<String, Object> m : medians) {
			assertEquals(1, ((Number) m.get("n")).intValue(), m.toString());
		}
	}

	@Test
	void leDelaiAuLaboratoireEtLAcheminementIgnorentBEtG() {
		Map<String, Object> lab = dashboard.slowestLabs(period(), 5, 1).get(0);
		assertEquals(1, ((Number) lab.get("total")).intValue());
		assertEquals(4.0, dbl(lab.get("avg_tat_days")));
		Map<String, Object> circuit = dashboard.circuits(period()).get(0);
		assertEquals(4, ((Number) circuit.get("collected")).intValue());
		assertEquals(1.0, dbl(circuit.get("median_transport_days")));
	}

	@Test
	void leTatDeLaListeEstVidePourLesEchantillonsExclus() {
		Map<Integer, Map<String, Object>> rows = new java.util.HashMap<>();
		for (Map<String, Object> r : jdbc.queryForList("SELECT s.id, " + TatSql.SAMPLE_DAYS + " AS tat, NOT "
				+ TatSql.DATES_IN_RANGE + " AS excluded FROM sample s "
				+ "JOIN sample_status ss2 ON ss2.id = s.sample_status_id", Map.of())) {
			rows.put(((Number) r.get("id")).intValue(), r);
		}
		assertEquals(10, ((Number) rows.get(sampleA).get("tat")).intValue());
		assertEquals(Boolean.FALSE, rows.get(sampleA).get("excluded"));
		for (int excluded : new int[] { sampleB, sampleC, sampleD, sampleG }) {
			assertNull(rows.get(excluded).get("tat"));
			assertEquals(Boolean.TRUE, rows.get(excluded).get("excluded"));
		}
		// Dossier terminé sans sa date de fin : pas de TAT non plus, mais pour
		// une autre raison, que la liste affiche dans son infobulle.
		assertNull(rows.get(sampleF).get("tat"));
		assertEquals(Boolean.FALSE, rows.get(sampleF).get("excluded"));
	}

	@Test
	void lesRapportsPdfLeSignalentEnPiedDePage() throws Exception {
		for (String report : List.of("conveyor_report.jasper", "lab_report.jasper", "district_report.jasper",
				"region_report.jasper")) {
			String xml = net.sf.jasperreports.engine.JasperExportManager
					.exportReportToXml(new ReportServiceImpl().fill(new org.itech.labSampleTracker.dto.ReportItem(), report))
					.replace('\u00a0', ' ');
			assertTrue(xml.contains("Délais calculés hors échantillons dont une date d'étape précède le 1er janvier 2024 ou est dans le futur."),
					report);
		}
	}

	@Test
	void uneDateDansLeFuturSortDesDureesEtLEchantillonResteCompte() {
		Map<String, Object> g = jdbc.queryForMap("SELECT " + TatSql.SAMPLE_DAYS + " AS tat, " + TatSql.DAYS
				+ " AS days, NOT " + TatSql.DATES_IN_RANGE + " AS excluded FROM sample s "
				+ "JOIN sample_status ss2 ON ss2.id = s.sample_status_id WHERE s.id = " + sampleG, Map.of());
		assertNull(g.get("tat"));
		assertNull(g.get("days"));
		assertEquals(Boolean.TRUE, g.get("excluded"));
		Map<String, Object> a = jdbc.queryForMap("SELECT " + TatSql.DAYS + " AS days, NOT " + TatSql.DATES_IN_RANGE
				+ " AS excluded FROM sample s WHERE s.id = " + sampleA, Map.of());
		assertEquals(10.0, dbl(a.get("days")));
		assertEquals(Boolean.FALSE, a.get("excluded"));
		// G reste dans les volumes : collecté dans la période, comme A.
		Map<String, Object> funnel = dashboard.funnel(period());
		assertEquals(4, ((Number) funnel.get("total")).intValue());
		assertEquals(0, new BigDecimal("10.0").compareTo((BigDecimal) funnel.get("tat_avg_days")));
	}

	@Test
	void controleDeCoherenceAuVert() {
		List<ConsistencyCheckService.Check> all = checks.indicators(period());
		assertTrue(all.stream().allMatch(ConsistencyCheckService.Check::ok), all.toString());
	}
}
