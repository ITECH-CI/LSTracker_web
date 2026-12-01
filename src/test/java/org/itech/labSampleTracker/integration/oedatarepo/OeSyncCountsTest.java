package org.itech.labSampleTracker.integration.oedatarepo;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.itech.labSampleTracker.dao.SampleRepository;
import org.itech.labSampleTracker.testsupport.PostgresSchema;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Comptages de l'écran de synchronisation OpenELIS, sur PostgreSQL : SQL des
 * requêtes du dépôt, exécuté tel quel. Labo A : un échantillon reçu sans
 * numéro labo, un accepté sans numéro, un en cours d'acheminement (pas encore
 * reçu), un analysé (terminé) ; labo B : un reçu sans numéro. Avec numéro
 * labo : un épuisé (5 essais introuvables), un à 2 essais, un jamais examiné.
 */
@Testcontainers(disabledWithoutDocker = true)
class OeSyncCountsTest {

	@Container
	static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:14");

	private static NamedParameterJdbcTemplate jdbc;

	@BeforeAll
	static void schemaAndData() throws Exception {
		jdbc = PostgresSchema.create(PG);
		int labA = id("INSERT INTO lab (lab_name, lab_type, created_at) VALUES ('Labo A', 'DISTRICT', now()) RETURNING id");
		int labB = id("INSERT INTO lab (lab_name, lab_type, created_at) VALUES ('Labo B', 'DISTRICT', now()) RETURNING id");
		int site = id("INSERT INTO site (name, dhis_code, district_id) VALUES ('Site', 'S', (SELECT min(id) FROM district)) RETURNING id");
		int user = id("SELECT id FROM app_user WHERE login = 'admin'");
		sample(site, user, labA, "RECEIVED_AT_DISTRICT_LAB", null, null);
		sample(site, user, labA, "ACCEPTED_AT_DISTRICT_LAB", " ", null);
		sample(site, user, labA, "ON_TRANSIT", null, null);
		sample(site, user, labA, "ANALYSIS_DONE", null, null);
		sample(site, user, labB, "RECEIVED_AT_REFERENCE_LAB", null, null);
		sample(site, user, labA, "ACCEPTED_AT_DISTRICT_LAB", "LAB-1", "5, 'NOT_FOUND'");
		sample(site, user, labA, "ACCEPTED_AT_DISTRICT_LAB", "LAB-2", "2, 'NOT_FOUND'");
		sample(site, user, labA, "ACCEPTED_AT_DISTRICT_LAB", "LAB-3", null);
	}

	private static int id(String sql) {
		return jdbc.queryForObject(sql, Map.of(), Integer.class);
	}

	private static void sample(int site, int user, int lab, String status, String labNumber, String sync) {
		int retrieving = id("INSERT INTO sample_retrieving (app_user_id, site_id, entered_date, sample_retrieve_date) "
				+ "VALUES (" + user + ", " + site + ", now(), now()) RETURNING id");
		int sample = id("INSERT INTO sample (patient_identifier, collection_date, created_at, lastupdated_at, "
				+ "sample_status_id, sample_type_id, sample_retrieving_id, reference_lab_id, lab_number) VALUES ('P', "
				+ "now(), now(), now(), (SELECT id FROM sample_status WHERE status = '" + status + "'), "
				+ "(SELECT id FROM sample_type WHERE name = 'CV'), " + retrieving + ", " + lab + ", "
				+ (labNumber == null ? "NULL" : "'" + labNumber + "'") + ") RETURNING id");
		if (sync != null) {
			jdbc.update("INSERT INTO oedatarepo_sample_sync (sample_id, attempts, last_outcome, last_at) VALUES ("
					+ sample + ", " + sync + ", now())", Map.of());
		}
	}

	private static String sql(String method) {
		Method m = Arrays.stream(SampleRepository.class.getMethods()).filter(x -> x.getName().equals(method))
				.findFirst().orElseThrow();
		return m.getAnnotation(Query.class).value();
	}

	@Test
	void echantillonsRecusSansNumeroLaboParLaboratoire() {
		List<Map<String, Object>> rows = jdbc.queryForList(sql("countWithoutLabNumberByLab"), Map.of());
		assertEquals(2, rows.size());
		assertEquals("Labo A", rows.get(0).get("lab"));
		assertEquals(2L, ((Number) rows.get(0).get("n")).longValue());
		assertEquals("Labo B", rows.get(1).get("lab"));
		assertEquals(1L, ((Number) rows.get(1).get("n")).longValue());
	}

	@Test
	void epuisesExclusDesEligibles() {
		assertEquals(1L, jdbc.queryForObject(sql("countExhaustedForAnalysisSync"), Map.of("maxAttempts", 5), Long.class));
		List<Map<String, Object>> eligible = jdbc.queryForList(sql("findEligibleForAnalysisSync"),
				Map.of("maxAttempts", 5, "maxRows", 100));
		assertEquals(List.of("LAB-2", "LAB-3"), eligible.stream().map(r -> (String) r.get("lab_number")).sorted().toList());
	}
}
