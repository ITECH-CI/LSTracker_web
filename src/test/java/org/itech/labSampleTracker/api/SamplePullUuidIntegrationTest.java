package org.itech.labSampleTracker.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

import org.itech.labSampleTracker.dao.SampleRepository;
import org.itech.labSampleTracker.entities.Sample;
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
 * L'uuid renvoyé au mobile par /api_v2/sync/samples/pull est celui de la base,
 * stable d'un pull à l'autre : le mobile suit ses échantillons, leurs refus et
 * leurs conflits par uuid. Un échantillon créé sans uuid, par l'application ou
 * par une insertion directe, en reçoit un à la création.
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
class SamplePullUuidIntegrationTest {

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
	@Autowired
	private SampleRepository sampleRepo;

	private int admin;
	private Sample created;

	@BeforeAll
	void samples() {
		admin = jdbc.queryForObject("SELECT id FROM app_user WHERE login = 'admin'", Map.of(), Integer.class);
		int site = jdbc.queryForObject("INSERT INTO site (name, dhis_code, district_id) VALUES ('Site U', 'U-1', "
				+ "(SELECT min(id) FROM district)) RETURNING id", Map.of(), Integer.class);

		// Insertions directes sans uuid (valeur par défaut de la colonne).
		for (String patient : new String[] { "U-SQL-1", "U-SQL-2", "U-SQL-3" }) {
			jdbc.update("INSERT INTO sample (patient_identifier, collection_date, created_at, lastupdated_at, "
					+ "sample_status_id, sample_type_id, sample_nature, requester_site_id) VALUES (:p, "
					+ "now() - interval '2 days', now(), now(), (SELECT id FROM sample_status WHERE status = "
					+ "'ON_TRANSIT'), (SELECT id FROM sample_type WHERE name = 'CV'), 'DBS', :site)",
					Map.of("p", patient, "site", site));
		}

		// Création par l'application, sans uuid (saisie web, ancienne API).
		Sample s = new Sample();
		s.setPatientIdentifier("U-JPA");
		s.setSampleNature("DBS");
		s.setSampleTypeId(jdbc.queryForObject("SELECT id FROM sample_type WHERE name = 'CV'", Map.of(),
				Integer.class));
		s.setSampleStatusId(jdbc.queryForObject("SELECT id FROM sample_status WHERE status = 'ON_TRANSIT'",
				Map.of(), Integer.class));
		s.setRequesterSiteId((long) site);
		Date now = new Date();
		s.setCollectionDate(new Date(now.getTime() - 86_400_000L));
		s.setCreatedAt(now);
		s.setLastupdatedAt(now);
		created = sampleRepo.save(s);
	}

	/** patient_identifier → uuid des échantillons du test, lus dans un pull. */
	private Map<String, String> pull() throws Exception {
		String role = jdbc.queryForObject("SELECT role FROM app_user WHERE id = :id", Map.of("id", admin),
				String.class);
		String body = mvc.perform(get("/api_v2/sync/samples/pull").header("Authorization",
				"Bearer " + jwtService.generateToken("admin", role, (long) admin))).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8);
		JsonNode samples = JSON.readTree(body).get("samples");
		assertNotNull(samples, body);
		Map<String, String> uuids = new HashMap<>();
		for (JsonNode s : samples) {
			String patient = s.path("patient_identifier").asText("");
			if (patient.startsWith("U-")) {
				JsonNode u = s.get("uuid");
				uuids.put(patient, u == null || u.isNull() ? null : u.asText());
			}
		}
		return uuids;
	}

	@Test
	void unEchantillonCreeParLApplicationRecoitUnUuid() {
		assertNotNull(created.getUuid());
		assertEquals(36, created.getUuid().length());
		assertEquals(created.getUuid(), jdbc.queryForObject("SELECT uuid FROM sample WHERE id = :id",
				Map.of("id", created.getId()), String.class));
	}

	@Test
	void deuxPullsSuccessifsRenvoientLeMemeUuidPourChaqueEchantillon() throws Exception {
		Map<String, String> first = pull();
		Map<String, String> second = pull();
		assertEquals(4, first.size(), first.toString());
		assertTrue(first.values().stream().allMatch(u -> u != null && u.length() == 36), first.toString());
		assertEquals(first, second);
		for (Map.Entry<String, String> e : first.entrySet()) {
			assertEquals(jdbc.queryForObject("SELECT uuid FROM sample WHERE patient_identifier = :p",
					Map.of("p", e.getKey()), String.class), e.getValue(), "uuid de la base : " + e.getKey());
		}
	}
}
