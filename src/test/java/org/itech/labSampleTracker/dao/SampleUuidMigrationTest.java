package org.itech.labSampleTracker.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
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
 * Attribution d'un uuid aux échantillons qui n'en ont pas, puis uuid
 * obligatoire, et unique s'il n'existe aucun doublon. Base PostgreSQL réelle :
 * les échantillons sont créés avant les changesets, comme en production.
 * Deux bases : l'une sans doublon, l'autre avec un uuid partagé par deux
 * échantillons, qui ne doit rien forcer.
 */
@Testcontainers(disabledWithoutDocker = true)
class SampleUuidMigrationTest {

	@Container
	static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:14");

	private static final String FIRST = "012-sample-uuid-fill";

	private static NamedParameterJdbcTemplate clean;
	private static NamedParameterJdbcTemplate withDuplicates;
	private static String withDuplicatesUrl;

	@BeforeAll
	static void migrate() throws Exception {
		clean = migrate(PG.getJdbcUrl(), jdbc -> {
			insert(jdbc, "P-NUL-1", null);
			insert(jdbc, "P-NUL-2", null);
			insert(jdbc, "P-VIDE", "  ");
			insert(jdbc, "P-GARDE", "garde-1");
		});
		try (Connection c = DriverManager.getConnection(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword())) {
			c.createStatement().execute("CREATE DATABASE doublons");
		}
		withDuplicatesUrl = PG.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/doublons$1");
		withDuplicates = migrate(withDuplicatesUrl, jdbc -> {
			insert(jdbc, "P-DOUBLON-1", "doublon");
			insert(jdbc, "P-DOUBLON-2", "doublon");
			insert(jdbc, "P-NUL", null);
		});
	}

	/** Changelog jusqu'au changeset {@link #FIRST} exclu, données, puis la suite. */
	private static NamedParameterJdbcTemplate migrate(String baseUrl, Consumer<NamedParameterJdbcTemplate> seed)
			throws Exception {
		try (Connection c = DriverManager.getConnection(baseUrl, PG.getUsername(), PG.getPassword())) {
			c.createStatement().execute("CREATE SCHEMA sample_tracker");
		}
		String url = schemaUrl(baseUrl);
		NamedParameterJdbcTemplate jdbc = new NamedParameterJdbcTemplate(
				new DriverManagerDataSource(url, PG.getUsername(), PG.getPassword()));
		try (Connection c = DriverManager.getConnection(url, PG.getUsername(), PG.getPassword())) {
			Liquibase liquibase = liquibase(c);
			List<ChangeSet> all = liquibase.getDatabaseChangeLog().getChangeSets();
			int before = 0;
			while (!all.get(before).getId().equals(FIRST)) {
				before++;
			}
			liquibase.update(before, "");
			jdbc.update("INSERT INTO site (name, dhis_code, district_id) VALUES ('Site', 'SITE', "
					+ "(SELECT min(id) FROM district))", Map.of());
			seed.accept(jdbc);
			liquibase.update("");
		}
		return jdbc;
	}

	private static String schemaUrl(String baseUrl) {
		return baseUrl + (baseUrl.contains("?") ? "&" : "?") + "currentSchema=sample_tracker";
	}

	private static Liquibase liquibase(Connection c) throws Exception {
		Database db = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(c));
		db.setDefaultSchemaName("sample_tracker");
		return new Liquibase("db/changelog/master.xml", new ClassLoaderResourceAccessor(), db);
	}

	private static void insert(NamedParameterJdbcTemplate jdbc, String patient, String uuid) {
		jdbc.update("INSERT INTO sample (patient_identifier, collection_date, created_at, lastupdated_at, "
				+ "sample_status_id, sample_type_id, sample_nature, requester_site_id, uuid) VALUES (:p, now(), now(), "
				+ "now(), (SELECT id FROM sample_status WHERE status = 'ON_TRANSIT'), "
				+ "(SELECT id FROM sample_type WHERE name = 'CV'), 'DBS', (SELECT min(id) FROM site), :u)",
				new MapSqlParameterSource("p", patient).addValue("u", uuid));
	}

	private static String uuidOf(NamedParameterJdbcTemplate jdbc, String patient) {
		return jdbc.queryForObject("SELECT uuid FROM sample WHERE patient_identifier = :p", Map.of("p", patient),
				String.class);
	}

	private static boolean notNull(NamedParameterJdbcTemplate jdbc) {
		return "NO".equals(jdbc.queryForObject("SELECT is_nullable FROM information_schema.columns "
				+ "WHERE table_schema = 'sample_tracker' AND table_name = 'sample' AND column_name = 'uuid'", Map.of(),
				String.class));
	}

	private static boolean uniqueIndex(NamedParameterJdbcTemplate jdbc) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM pg_indexes WHERE schemaname = 'sample_tracker' "
				+ "AND indexname = 'uk_sample_uuid'", Map.of(), Integer.class) == 1;
	}

	@Test
	void lesEchantillonsSansUuidEnRecoiventUnDistinct() {
		List<String> filled = List.of(uuidOf(clean, "P-NUL-1"), uuidOf(clean, "P-NUL-2"), uuidOf(clean, "P-VIDE"));
		for (String u : filled) {
			assertNotNull(u);
			assertEquals(36, u.length(), u);
		}
		assertEquals(3, new HashSet<>(filled).size(), "uuids distincts");
		assertEquals("garde-1", uuidOf(clean, "P-GARDE"), "un uuid existant n'est pas modifié");
	}

	@Test
	void sansDoublonLUuidDevientObligatoireEtUnique() {
		assertTrue(notNull(clean));
		assertTrue(uniqueIndex(clean));
		assertEquals(0, clean.queryForObject("SELECT COUNT(*) FROM sample_uuid_duplicate", Map.of(), Integer.class));
	}

	@Test
	void unEchantillonInsereSansUuidEnRecoitUn() {
		clean.update("INSERT INTO sample (patient_identifier, collection_date, created_at, lastupdated_at, "
				+ "sample_status_id, sample_type_id, sample_nature, requester_site_id) VALUES ('P-NOUVEAU', now(), "
				+ "now(), now(), (SELECT id FROM sample_status WHERE status = 'ON_TRANSIT'), "
				+ "(SELECT id FROM sample_type WHERE name = 'CV'), 'DBS', (SELECT min(id) FROM site))", Map.of());
		assertEquals(36, uuidOf(clean, "P-NOUVEAU").length());
	}

	@Test
	void avecDoublonsRienNEstForceEtLesDoublonsSontListes() throws Exception {
		assertTrue(notNull(withDuplicates), "uuid obligatoire même avec doublons");
		assertEquals(36, uuidOf(withDuplicates, "P-NUL").length());
		assertEquals("doublon", uuidOf(withDuplicates, "P-DOUBLON-1"));
		assertEquals("doublon", uuidOf(withDuplicates, "P-DOUBLON-2"));
		assertFalse(uniqueIndex(withDuplicates), "index unique non forcé");

		Map<String, Object> dup = withDuplicates.queryForMap("SELECT uuid, sample_count, sample_ids "
				+ "FROM sample_uuid_duplicate", Map.of());
		assertEquals("doublon", dup.get("uuid"));
		assertEquals(2L, ((Number) dup.get("sample_count")).longValue());
		List<Integer> ids = withDuplicates.queryForList("SELECT id FROM sample WHERE uuid = 'doublon' ORDER BY id",
				Map.of(), Integer.class);
		assertEquals(ids.get(0) + ", " + ids.get(1), dup.get("sample_ids"));

		// Doublon traité : l'index unique est créé à la mise à jour suivante.
		withDuplicates.update("UPDATE sample SET uuid = gen_random_uuid()::text WHERE patient_identifier = "
				+ "'P-DOUBLON-2'", Map.of());
		try (Connection c = DriverManager.getConnection(schemaUrl(withDuplicatesUrl), PG.getUsername(),
				PG.getPassword())) {
			liquibase(c).update("");
		}
		assertTrue(uniqueIndex(withDuplicates));
	}
}
