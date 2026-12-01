package org.itech.labSampleTracker.service_impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.itech.labSampleTracker.dao.DashboardAdvancedRepository;
import org.itech.labSampleTracker.dao.ReportJdbcRepository;
import org.itech.labSampleTracker.dto.DashboardFilter;
import org.itech.labSampleTracker.dto.MonthlyMileage;
import org.itech.labSampleTracker.dto.ReportItem;
import org.itech.labSampleTracker.testsupport.PostgresSchema;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import net.sf.jasperreports.engine.JasperExportManager;

/**
 * Kilométrage par mois des rapports convoyeur et district : même règle que
 * la distance totale du tableau de bord (trajet partagé compté une fois,
 * relevés aberrants écartés), et même total pour les mêmes filtres.
 *
 * <p>District A, convoyeur 1 : un trajet de collecte 100 → 150 partagé par
 * deux échantillons d'octobre et un de novembre, un trajet de remise des
 * résultats 200 → 230 en octobre, un trajet 300 → 340 en novembre, et deux
 * relevés aberrants (départ à 0, trajet de plus de 1 000 km). District B,
 * convoyeur 2 : un trajet 500 → 560 en novembre.
 */
@Testcontainers(disabledWithoutDocker = true)
class MileageByMonthTest {

	@Container
	static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:14");

	private static final LocalDate START = LocalDate.of(2026, 10, 1), END = LocalDate.of(2026, 11, 30);

	private static NamedParameterJdbcTemplate jdbc;
	private static DashboardAdvancedRepository dashboard;
	private static ReportJdbcRepository reports;
	private static int districtA, rider1, rider2;

	@BeforeAll
	static void schemaAndData() throws Exception {
		jdbc = PostgresSchema.create(PG);
		dashboard = new DashboardAdvancedRepository(jdbc);
		reports = new ReportJdbcRepository(jdbc);
		List<Map<String, Object>> districts = jdbc.queryForList(
				"SELECT DISTINCT ON (region_id) id FROM district ORDER BY region_id, id LIMIT 2", Map.of());
		districtA = num(districts.get(0).get("id"));
		int districtB = num(districts.get(1).get("id"));
		int siteA = id("INSERT INTO site (name, dhis_code, district_id) VALUES ('Site A', 'S-A', " + districtA
				+ ") RETURNING id");
		int siteB = id("INSERT INTO site (name, dhis_code, district_id) VALUES ('Site B', 'S-B', " + districtB
				+ ") RETURNING id");
		rider1 = id("SELECT id FROM app_user WHERE login = 'admin'");
		rider2 = id("INSERT INTO app_user (login, password, phone_contact, role) VALUES ('conv2', 'x', '0700000002', "
				+ "'CONVOYEUR') RETURNING id");

		sample(siteA, rider1, "2026-10-05", "100, 150", "200, 230");
		sample(siteA, rider1, "2026-10-20", "100, 150", "NULL, NULL");
		sample(siteA, rider1, "2026-11-03", "100, 150", "NULL, NULL");
		sample(siteA, rider1, "2026-11-10", "300, 340", "NULL, NULL");
		sample(siteA, rider1, "2026-11-12", "0, 4800", "NULL, NULL");
		sample(siteA, rider1, "2026-11-14", "1000, 2500", "NULL, NULL");
		sample(siteB, rider2, "2026-11-15", "500, 560", "NULL, NULL");
		sample(siteA, rider1, "2026-12-02", "900, 950", "NULL, NULL");
	}

	private static int id(String sql) {
		return jdbc.queryForObject(sql, Map.of(), Integer.class);
	}

	private static int num(Object v) {
		return ((Number) v).intValue();
	}

	private static void sample(int site, int rider, String collected, String collection, String result) {
		int retrieving = id("INSERT INTO sample_retrieving (app_user_id, site_id, entered_date, sample_retrieve_date) "
				+ "VALUES (" + rider + ", " + site + ", now(), '" + collected + "') RETURNING id");
		jdbc.update("INSERT INTO sample (patient_identifier, collection_date, created_at, lastupdated_at, "
				+ "sample_status_id, sample_type_id, sample_retrieving_id, collection_start_mileage, "
				+ "collection_end_mileage, result_start_mileage, result_end_mileage) VALUES ('P', '" + collected
				+ "', now(), now(), (SELECT id FROM sample_status WHERE status = 'ON_TRANSIT'), "
				+ "(SELECT id FROM sample_type WHERE name = 'CV'), " + retrieving + ", " + collection + ", " + result
				+ ")", Map.of());
	}

	private static DashboardFilter filter(Integer district) {
		return new DashboardFilter(START, END, null, district, null, null, null, null, null);
	}

	private static String months(List<Map<String, Object>> rows) {
		StringBuilder b = new StringBuilder();
		for (Map<String, Object> r : rows) {
			b.append(r.get("month")).append('=').append(r.get("km")).append('/').append(r.get("trips")).append(' ');
		}
		return b.toString().trim();
	}

	@Test
	void trajetPartageCompteUneFoisAuPremierMoisRelevesAberrantsEcartes() {
		// Octobre : 100 → 150 (partagé, compté une fois) et 200 → 230 ; novembre : 300 → 340.
		assertEquals("2026-10-01=80/2 2026-11-01=40/1", months(reports.mileageByMonth(filter(districtA), null)));
		// Sans filtre de zone : le trajet du district B s'ajoute à novembre.
		assertEquals("2026-10-01=80/2 2026-11-01=100/2", months(reports.mileageByMonth(filter(null), null)));
	}

	@Test
	void memeTotalQueLeTableauDeBord() {
		for (Integer district : new Integer[] { null, districtA }) {
			Map<String, Object> coverage = dashboard.coverage(filter(district));
			List<Map<String, Object>> rows = reports.mileageByMonth(filter(district), null);
			assertEquals(num(coverage.get("total_distance_km")), ConsistencyCheckService.sum(rows, "km"));
			assertEquals(num(coverage.get("trips")), ConsistencyCheckService.sum(rows, "trips"));
		}
	}

	@Test
	void rapportConvoyeurLimiteASesCollectes() {
		assertEquals("2026-11-01=60/1", months(reports.mileageByMonth(filter(null), rider2)));
	}

	@Test
	void leModeleAfficheLesMoisEtLeTotal() throws Exception {
		ReportItem item = new ReportItem();
		for (Map<String, Object> r : reports.mileageByMonth(filter(districtA), null)) {
			MonthlyMileage m = new MonthlyMileage(((java.sql.Date) r.get("month")).toLocalDate(), num(r.get("km")),
					num(r.get("trips")));
			item.addMileage(m);
		}
		for (String report : List.of("conveyor_report.jasper", "district_report.jasper")) {
			String xml = JasperExportManager.exportReportToXml(new ReportServiceImpl().fill(item, report))
					.replace('\u00a0', ' ');
			for (String expected : List.of("Kilométrage parcouru par mois", "Octobre 2026", "Novembre 2026", "[120]", "[80]", "[3]",
					"Trajet partagé", "1 000 km au plus")) {
				assertTrue(xml.toLowerCase().contains(expected.toLowerCase()), report + " : " + expected);
			}
		}
	}
}
