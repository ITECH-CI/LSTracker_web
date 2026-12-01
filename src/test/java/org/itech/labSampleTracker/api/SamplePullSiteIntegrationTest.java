package org.itech.labSampleTracker.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.Map;

import org.itech.labSampleTracker.security.JwtService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Site et date d'enlèvement renvoyés au mobile par /api_v2/sync/samples/pull :
 * le site de la collecte l'emporte dès qu'il existe, sinon le site
 * demandeur ; la date d'enlèvement de l'échantillon, sinon celle de la
 * collecte, sinon aucune.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
		"app.jwt.secret=bHN0cmFja2VyLWludGVncmF0aW9uLXRlc3RzLW9ubHktc2VjcmV0LWtleS1ub3QtZm9yLXByb2R1Y3Rpb24tdXNlLTAwMDE=",
		"spring.liquibase.default-schema=sample_tracker",
		"management.server.port=-1",
		"logging.file.name=",
		"lstracker.oedatarepo.enabled=false" })
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SamplePullSiteIntegrationTest {

	@Container
	static final PostgreSQLContainer<?> PG;

	static {
		PG = new PostgreSQLContainer<>("postgres:14").withInitScript("testcontainers/create-schema.sql");
	}

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		PG.start();
		registry.add("spring.datasource.url", () -> PG.getJdbcUrl() + "&currentSchema=sample_tracker");
		registry.add("spring.datasource.username", PG::getUsername);
		registry.add("spring.datasource.password", PG::getPassword);
	}

	private static final ObjectMapper JSON = new ObjectMapper();

	@Autowired
	private MockMvc mvc;
	@Autowired
	private NamedParameterJdbcTemplate jdbc;
	@Autowired
	private JwtService jwtService;

	private int siteCollecte, siteDemandeur, admin;
	private final OffsetDateTime pickup = OffsetDateTime.parse("2026-11-20T08:30:00Z");
	private final OffsetDateTime retrieve = OffsetDateTime.parse("2026-11-19T07:00:00Z");
	private JsonNode pulled;

	@BeforeAll
	void samples() throws Exception {
		siteCollecte = id("INSERT INTO site (name, dhis_code, district_id) VALUES ('Site collecte', 'COLL-1', "
				+ "(SELECT min(id) FROM district)) RETURNING id");
		siteDemandeur = id("INSERT INTO site (name, dhis_code, district_id) VALUES ('Site demandeur', 'DEM-1', "
				+ "(SELECT min(id) FROM district)) RETURNING id");
		admin = id("SELECT id FROM app_user WHERE login = 'admin'");

		// Collecte sans site demandeur, avec et sans date d'enlèvement.
		sample("P-COLLECTE", retrieving(), null, null);
		sample("P-COLLECTE-PICKUP", retrieving(), null, pickup);
		// Collecte et site demandeur différent.
		sample("P-LES-DEUX", retrieving(), siteDemandeur, null);
		// Sans collecte : site demandeur, avec et sans date d'enlèvement.
		sample("P-DEMANDEUR", null, siteDemandeur, null);
		sample("P-DEMANDEUR-PICKUP", null, siteDemandeur, pickup);

		String role = jdbc.queryForObject("SELECT role FROM app_user WHERE id = :id", Map.of("id", admin), String.class);
		String body = mvc.perform(get("/api_v2/sync/samples/pull").header("Authorization",
				"Bearer " + jwtService.generateToken("admin", role, (long) admin))).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8);
		pulled = JSON.readTree(body).get("samples");
		assertNotNull(pulled, body);
	}

	private int id(String sql) {
		return jdbc.queryForObject(sql, Map.of(), Integer.class);
	}

	private Integer retrieving() {
		return jdbc.queryForObject("INSERT INTO sample_retrieving (app_user_id, site_id, entered_date, "
				+ "sample_retrieve_date) VALUES (:u, :s, now(), :d) RETURNING id",
				Map.of("u", admin, "s", siteCollecte, "d", java.sql.Timestamp.from(retrieve.toInstant())),
				Integer.class);
	}

	private void sample(String patient, Integer retrieving, Integer requester, OffsetDateTime pickupDate) {
		var p = new org.springframework.jdbc.core.namedparam.MapSqlParameterSource().addValue("patient", patient)
				.addValue("retrieving", retrieving).addValue("requester", requester)
				.addValue("requesterName", requester == null ? null : "Site demandeur")
				.addValue("requesterCode", requester == null ? null : "DEM-1")
				.addValue("pickup", pickupDate == null ? null : java.sql.Timestamp.from(pickupDate.toInstant()));
		jdbc.update("INSERT INTO sample (patient_identifier, collection_date, created_at, lastupdated_at, "
				+ "sample_status_id, sample_type_id, sample_nature, sample_retrieving_id, requester_site_id, "
				+ "requester_site_name, requester_site_code, pickup_date, uuid) VALUES (:patient, now() - interval '2 days', "
				+ "now(), now(), (SELECT id FROM sample_status WHERE status = 'ON_TRANSIT'), "
				+ "(SELECT id FROM sample_type WHERE name = 'CV'), 'DBS', :retrieving, :requester, :requesterName, "
				+ ":requesterCode, :pickup, gen_random_uuid()::text)", p);
	}

	private JsonNode pulledSample(String patient) {
		for (JsonNode s : pulled) {
			if (patient.equals(s.get("patient_identifier").asText())) {
				return s;
			}
		}
		throw new AssertionError("absent du pull : " + patient);
	}

	private void assertSite(JsonNode s, int id, String name, String code) {
		assertEquals(id, s.get("from_site_id").asInt(), s.toString());
		assertEquals(name, s.get("from_site_name").asText());
		assertEquals(code, s.get("from_site_code").asText());
	}

	private static OffsetDateTime date(JsonNode s) {
		return OffsetDateTime.parse(s.get("pickup_date").asText());
	}

	@Test
	void collecteSansSiteDemandeurSortAvecLeSiteDeLaCollecte() {
		assertSite(pulledSample("P-COLLECTE"), siteCollecte, "Site collecte", "COLL-1");
	}

	@Test
	void collecteEtSiteDemandeurSortAvecLeSiteDeLaCollecte() {
		assertSite(pulledSample("P-LES-DEUX"), siteCollecte, "Site collecte", "COLL-1");
	}

	@Test
	void sansCollecteSortAvecLeSiteDemandeur() {
		assertSite(pulledSample("P-DEMANDEUR"), siteDemandeur, "Site demandeur", "DEM-1");
	}

	@Test
	void dateDEnlevementDeLEchantillonSinonDeLaCollecteSinonAucune() {
		assertEquals(pickup.toInstant(), date(pulledSample("P-COLLECTE-PICKUP")).toInstant(), "date de l'échantillon");
		assertEquals(retrieve.toInstant(), date(pulledSample("P-COLLECTE")).toInstant(), "date de la collecte");
		assertEquals(pickup.toInstant(), date(pulledSample("P-DEMANDEUR-PICKUP")).toInstant(),
				"date de l'échantillon, sans collecte (levait une exception)");
		JsonNode none = pulledSample("P-DEMANDEUR").get("pickup_date");
		assertTrue(none == null || none.isNull(), "aucune date");
	}
}
