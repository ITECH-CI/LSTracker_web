package org.itech.labSampleTracker.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import liquibase.Liquibase;
import liquibase.changelog.ChangeSet;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;

/**
 * Reprise de sample.sample_nature (texte libre) vers le référentiel des
 * natures du prélèvement : correspondance exacte sur le code, sans tenir
 * compte de la casse ni des espaces ; un texte non reconnu reste dans
 * l'échantillon et figure dans la vue sample_nature_unrecognized. Base
 * PostgreSQL réelle : les échantillons sont créés avant le changeset, comme
 * en production.
 */
@Testcontainers(disabledWithoutDocker = true)
class SampleNatureMigrationTest {

	@Container
	static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:14");

	private static final String CHANGESET = "010-sample-nature";

	private static NamedParameterJdbcTemplate jdbc;

	@BeforeAll
	static void migrateAroundExistingSamples() throws Exception {
		try (Connection c = DriverManager.getConnection(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword())) {
			c.createStatement().execute("CREATE SCHEMA sample_tracker");
		}
		String url = PG.getJdbcUrl() + "&currentSchema=sample_tracker";
		jdbc = new NamedParameterJdbcTemplate(new DriverManagerDataSource(url, PG.getUsername(), PG.getPassword()));
		try (Connection c = DriverManager.getConnection(url, PG.getUsername(), PG.getPassword())) {
			Database db = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(c));
			db.setDefaultSchemaName("sample_tracker");
			Liquibase liquibase = new Liquibase("db/changelog/master.xml", new ClassLoaderResourceAccessor(), db);
			List<ChangeSet> all = liquibase.getDatabaseChangeLog().getChangeSets();
			int before = 0;
			while (!all.get(before).getId().equals(CHANGESET)) {
				before++;
			}
			liquibase.update(before, "");

			int site = jdbc.queryForObject("INSERT INTO site (name, dhis_code, district_id) VALUES ('Site', 'SITE', "
					+ "(SELECT min(id) FROM district)) RETURNING id", Map.of(), Integer.class);
			for (String nature : List.of("DBS", "dbs", " Sang total ", "SANG TOTAL", "plasma", "Autre", "Sang",
					"Sérum", "Sérum", "")) {
				jdbc.update("INSERT INTO sample (patient_identifier, collection_date, created_at, lastupdated_at, "
						+ "sample_status_id, sample_type_id, requester_site_id, sample_nature) VALUES ('P', now(), now(), "
						+ "now(), (SELECT id FROM sample_status WHERE status = 'ON_TRANSIT'), "
						+ "(SELECT id FROM sample_type WHERE name = 'CV'), " + site + ", :nature)",
						Map.of("nature", nature));
			}

			liquibase.update("");
		}
	}

	private static Integer natureOf(String text) {
		List<Integer> ids = jdbc.queryForList("SELECT DISTINCT sample_nature_id FROM sample WHERE sample_nature = :t",
				Map.of("t", text), Integer.class);
		assertEquals(1, ids.size(), text);
		return ids.get(0);
	}

	private static Integer natureId(String code) {
		return jdbc.queryForObject("SELECT id FROM sample_nature WHERE code = :c", Map.of("c", code), Integer.class);
	}

	@Test
	void leReferentielContientLesNaturesDuMobile() {
		List<Map<String, Object>> rows = jdbc.queryForList(
				"SELECT code, label, is_active, display_order FROM sample_nature ORDER BY display_order", Map.of());
		assertEquals(List.of("DBS", "SANG TOTAL", "PLASMA", "PSC", "CRACHAT", "LCR", "SELLES", "PV", "AUTRE"),
				rows.stream().map(r -> r.get("code")).toList());
		assertEquals(List.of("DBS", "Sang total", "Plasma", "PSC", "Crachat", "LCR", "Selles", "PV", "Autre"),
				rows.stream().map(r -> r.get("label")).toList());
		assertTrue(rows.stream().allMatch(r -> Boolean.TRUE.equals(r.get("is_active"))));
	}

	@Test
	void lesTextesConnusSontRattachesSansTenirCompteDeLaCasse() {
		assertEquals(natureId("DBS"), natureOf("DBS"));
		assertEquals(natureId("DBS"), natureOf("dbs"));
		assertEquals(natureId("SANG TOTAL"), natureOf(" Sang total "));
		assertEquals(natureId("SANG TOTAL"), natureOf("SANG TOTAL"));
		assertEquals(natureId("PLASMA"), natureOf("plasma"));
		assertEquals(natureId("AUTRE"), natureOf("Autre"));
	}

	@Test
	void lesTextesInconnusSontConservesEtListes() {
		assertNull(natureOf("Sang"));
		assertNull(natureOf("Sérum"));
		assertEquals(10, jdbc.queryForObject("SELECT COUNT(*) FROM sample", Map.of(), Integer.class),
				"aucun échantillon perdu");
		List<Map<String, Object>> unrecognized = jdbc.queryForList(
				"SELECT value, sample_count FROM sample_nature_unrecognized ORDER BY value", Map.of());
		assertEquals(2, unrecognized.size(), unrecognized.toString());
		assertEquals("Sang", unrecognized.get(0).get("value"));
		assertEquals(1L, ((Number) unrecognized.get(0).get("sample_count")).longValue());
		assertEquals("Sérum", unrecognized.get(1).get("value"));
		assertEquals(2L, ((Number) unrecognized.get(1).get("sample_count")).longValue());
	}

	@Test
	void lesNaturesDuBilanRecoiventUnOrdre() {
		List<Map<String, Object>> types = jdbc.queryForList(
				"SELECT id, display_order FROM sample_type ORDER BY id", Map.of());
		for (int i = 0; i < types.size(); i++) {
			assertEquals(i + 1, ((Number) types.get(i).get("display_order")).intValue());
		}
	}
}
