package org.itech.labSampleTracker.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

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
 * Attribution des uuid manquants des échantillons, sur PostgreSQL : les
 * échantillons existants sont créés avant le changeset, comme en production.
 * Sans doublon, la colonne devient NOT NULL et unique ; avec des doublons, rien
 * n'est forcé et la vue sample_uuid_duplicates les liste.
 */
@Testcontainers(disabledWithoutDocker = true)
class SampleUuidMigrationTest {

	@Container
	static final PostgreSQLContainer<?> CLEAN = new PostgreSQLContainer<>("postgres:14");
	@Container
	static final PostgreSQLContainer<?> DUPLICATES = new PostgreSQLContainer<>("postgres:14");

	private static NamedParameterJdbcTemplate clean;
	private static NamedParameterJdbcTemplate duplicates;

	@BeforeAll
	static void migrate() throws Exception {
		clean = migrate(CLEAN, Arrays.asList(null, null, null, "", "  ", "UUID-EXISTANT"));
		duplicates = migrate(DUPLICATES, Arrays.asList("DOUBLON", "DOUBLON", null));
	}

	/** Migre jusqu'avant le changeset, insère des échantillons avec ces uuid, puis termine la migration. */
	private static NamedParameterJdbcTemplate migrate(PostgreSQLContainer<?> pg, List<String> uuids) throws Exception {
		try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword())) {
			c.createStatement().execute("CREATE SCHEMA sample_tracker");
		}
		String url = pg.getJdbcUrl() + "&currentSchema=sample_tracker";
		NamedParameterJdbcTemplate jdbc = new NamedParameterJdbcTemplate(
				new DriverManagerDataSource(url, pg.getUsername(), pg.getPassword()));
		try (Connection c = DriverManager.getConnection(url, pg.getUsername(), pg.getPassword())) {
			Database db = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(c));
			db.setDefaultSchemaName("sample_tracker");
			Liquibase liquibase = new Liquibase("db/changelog/master.xml", new ClassLoaderResourceAccessor(), db);
			List<ChangeSet> all = liquibase.getDatabaseChangeLog().getChangeSets();
			int before = 0;
			while (!all.get(before).getId().equals("012-sample-uuid")) {
				before++;
			}
			liquibase.update(before, "");
			int site = jdbc.queryForObject("INSERT INTO site (name, dhis_code, district_id) VALUES ('Site', 'SITE', "
					+ "(SELECT min(id) FROM district)) RETURNING id", Map.of(), Integer.class);
			for (String uuid : uuids) {
				jdbc.update("INSERT INTO sample (patient_identifier, collection_date, created_at, lastupdated_at, "
						+ "sample_status_id, sample_type_id, requester_site_id, sample_nature, uuid) VALUES ('P', now(), "
						+ "now(), now(), (SELECT id FROM sample_status WHERE status = 'ON_TRANSIT'), "
						+ "(SELECT id FROM sample_type WHERE name = 'CV'), " + site + ", 'DBS', :uuid)",
						new MapSqlParameterSource("uuid", uuid));
			}
			liquibase.update("");
		}
		return jdbc;
	}

	private static boolean nullable(NamedParameterJdbcTemplate jdbc) {
		return "YES".equals(jdbc.queryForObject("SELECT is_nullable FROM information_schema.columns "
				+ "WHERE table_schema = 'sample_tracker' AND table_name = 'sample' AND column_name = 'uuid'", Map.of(),
				String.class));
	}

	private static boolean uniqueIndex(NamedParameterJdbcTemplate jdbc) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM pg_indexes WHERE schemaname = 'sample_tracker' "
				+ "AND indexname = 'uk_sample_uuid'", Map.of(), Integer.class) == 1;
	}

	@Test
	void chaqueEchantillonRecoitUnUuidUneFoisPourToutes() {
		List<String> uuids = clean.queryForList("SELECT uuid FROM sample WHERE patient_identifier = 'P' ORDER BY id",
				Map.of(), String.class);
		assertEquals(6, uuids.size());
		uuids.forEach(u -> assertTrue(u != null && !u.isBlank(), "uuid manquant"));
		assertEquals(6, uuids.stream().distinct().count(), "uuid distincts");
		assertEquals("UUID-EXISTANT", uuids.get(5), "uuid existant conservé");
		assertTrue(uuids.get(0).matches("[0-9a-f-]{36}"), uuids.get(0));
	}

	@Test
	void sansDoublonLaColonneDevientObligatoireEtUnique() {
		assertFalse(nullable(clean));
		assertTrue(uniqueIndex(clean));
		String existing = clean.queryForObject("SELECT uuid FROM sample LIMIT 1", Map.of(), String.class);
		assertThrows(Exception.class, () -> clean.update("UPDATE sample SET uuid = :u WHERE uuid <> :u",
				Map.of("u", existing)), "doublon refusé");
	}

	@Test
	void uneInsertionSansUuidEnRecoitUnParDefaut() {
		String uuid = clean.queryForObject("INSERT INTO sample (patient_identifier, collection_date, created_at, "
				+ "lastupdated_at, sample_status_id, sample_type_id, requester_site_id, sample_nature) VALUES ('Q', now(), "
				+ "now(), now(), (SELECT id FROM sample_status WHERE status = 'ON_TRANSIT'), "
				+ "(SELECT id FROM sample_type WHERE name = 'CV'), (SELECT min(id) FROM site), 'DBS') RETURNING uuid",
				Map.of(), String.class);
		assertNotNull(uuid);
	}

	@Test
	void avecDesDoublonsRienNEstForceEtIlsSontListes() {
		assertEquals(0, duplicates.queryForObject("SELECT COUNT(*) FROM sample WHERE uuid IS NULL", Map.of(),
				Integer.class), "uuid manquant attribué quand même");
		List<Map<String, Object>> listed = duplicates.queryForList("SELECT uuid, sample_count FROM sample_uuid_duplicates",
				Map.of());
		assertEquals(1, listed.size());
		assertEquals("DOUBLON", listed.get(0).get("uuid"));
		assertEquals(2L, ((Number) listed.get(0).get("sample_count")).longValue());
		assertTrue(nullable(duplicates));
		assertFalse(uniqueIndex(duplicates));
		assertEquals(0, duplicates.queryForObject("SELECT COUNT(*) FROM databasechangelog "
				+ "WHERE id = '013-sample-uuid-unique'", Map.of(), Integer.class), "à retenter au prochain démarrage");
	}

	@Test
	void unAvertissementSignaleLesDoublonsAuDemarrage() {
		String warning = org.itech.labSampleTracker.config.SampleUuidDuplicatesCheck.warning(duplicates).orElseThrow();
		assertTrue(warning.startsWith("1 uuid d'échantillon portés par plusieurs échantillons"), warning);
		assertTrue(warning.contains("DOUBLON (échantillons "), warning);
		assertTrue(org.itech.labSampleTracker.config.SampleUuidDuplicatesCheck.warning(clean).isEmpty(),
				"aucun avertissement sans doublon");
	}
}
