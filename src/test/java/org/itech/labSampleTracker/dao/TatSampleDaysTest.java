package org.itech.labSampleTracker.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.Arrays;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import liquibase.Liquibase;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;

/**
 * TAT de la liste des échantillons ({@link TatSql#SAMPLE_DAYS}) sur
 * PostgreSQL : un statut final sans la date de son étape n'a pas de TAT, au
 * lieu de courir jusqu'à aujourd'hui.
 */
@Testcontainers(disabledWithoutDocker = true)
class TatSampleDaysTest {

	@Container
	static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:14");

	private static NamedParameterJdbcTemplate jdbc;
	private static int site;

	@BeforeAll
	static void schema() throws Exception {
		try (Connection c = DriverManager.getConnection(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword())) {
			c.createStatement().execute("CREATE SCHEMA sample_tracker");
		}
		String url = PG.getJdbcUrl() + "&currentSchema=sample_tracker";
		try (Connection c = DriverManager.getConnection(url, PG.getUsername(), PG.getPassword())) {
			Database db = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(c));
			db.setDefaultSchemaName("sample_tracker");
			new Liquibase("db/changelog/master.xml", new ClassLoaderResourceAccessor(), db).update("");
		}
		jdbc = new NamedParameterJdbcTemplate(new DriverManagerDataSource(url, PG.getUsername(), PG.getPassword()));
		site = jdbc.queryForObject("INSERT INTO site (name, dhis_code, district_id) VALUES ('Site', 'SITE', "
				+ "(SELECT min(id) FROM district)) RETURNING id", Map.of(), Integer.class);
	}

	/** TAT d'un échantillon collecté il y a 10 jours, au statut donné, avec ses dates. */
	private static Integer tat(String status, String dateColumn, Integer daysAfterCollection) {
		String extra = dateColumn == null ? "" : ", " + dateColumn;
		String value = dateColumn == null ? ""
				: ", now() - interval '10 days' + interval '" + daysAfterCollection + " days'";
		int id = jdbc.queryForObject("INSERT INTO sample (patient_identifier, collection_date, created_at, "
				+ "lastupdated_at, sample_status_id, sample_type_id, requester_site_id, sample_nature" + extra
				+ ") VALUES ('P', now() - interval '10 days', now(), now(), "
				+ "(SELECT id FROM sample_status WHERE status = :status), "
				+ "(SELECT id FROM sample_type WHERE name = 'CV'), " + site + ", 'DBS'" + value + ") RETURNING id",
				Map.of("status", status), Integer.class);
		return jdbc.queryForObject("SELECT " + TatSql.SAMPLE_DAYS + " FROM sample s "
				+ "JOIN sample_status ss2 ON ss2.id = s.sample_status_id WHERE s.id = :id", Map.of("id", id),
				Integer.class);
	}

	@Test
	void resultatRenduSansDateDeRemise() {
		assertNull(tat("RESULT_ON_SITE", null, null));
		assertEquals(4, tat("RESULT_ON_SITE", "result_delivery_date", 4));
	}

	@Test
	void nonConformeSansDateDeRejet() {
		assertNull(tat("NON_CONFORM", null, null));
		assertEquals(2, tat("NON_CONFORM", "rejection_date", 2));
	}

	@Test
	void analyseEchoueeSansDateDeFinDAnalyse() {
		assertNull(tat("ANALYSIS_FAILED", null, null));
		assertEquals(6, tat("ANALYSIS_FAILED", "analysis_completed_date", 6));
	}

	@Test
	void unDossierEnCoursCourtJusquAMaintenant() {
		assertEquals(10, tat("ON_TRANSIT", null, null));
		assertEquals(10, tat("ACCEPTED_AT_DISTRICT_LAB", null, null));
	}

	@Test
	void laListeNeColorePlusLeTat() {
		Query q = Arrays.stream(SampleRepository.class.getMethods())
				.filter(m -> m.getName().equals("getSampleDetailsAdvanced")).findFirst().orElseThrow()
				.getAnnotation(Query.class);
		assertFalse(q.value().contains("sla_color"));
		assertTrue(q.value().contains(TatSql.SAMPLE_DAYS + " AS tat_days"));
	}
}
