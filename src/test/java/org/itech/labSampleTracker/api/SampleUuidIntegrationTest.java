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
import org.junit.jupiter.api.Test;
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
 * uuid stable des échantillons : tout échantillon créé par l'application en
 * reçoit un à la création, et deux récupérations successives par le mobile
 * renvoient le même uuid pour chaque échantillon.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
		"app.jwt.secret=bHN0cmFja2VyLWludGVncmF0aW9uLXRlc3RzLW9ubHktc2VjcmV0LWtleS1ub3QtZm9yLXByb2R1Y3Rpb24tdXNlLTAwMDE=",
		"spring.liquibase.default-schema=sample_tracker",
		"management.server.port=-1",
		"logging.file.name=",
		"lstracker.oedatarepo.enabled=false" })
@AutoConfigureMockMvc
class SampleUuidIntegrationTest {

	@Container
	static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:14")
			.withInitScript("testcontainers/create-schema.sql");

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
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
	private SampleRepository sampleRepository;
	@Autowired
	private JwtService jwtService;

	private int id(String sql) {
		return jdbc.queryForObject(sql, Map.of(), Integer.class);
	}

	/** patient_identifier vers uuid, tels que renvoyés par une récupération. */
	private Map<String, String> pull() throws Exception {
		Map<String, Object> admin = jdbc.queryForMap("SELECT id, role FROM app_user WHERE login = 'admin'", Map.of());
		String token = jwtService.generateToken("admin", (String) admin.get("role"),
				((Number) admin.get("id")).longValue());
		String body = mvc.perform(get("/api_v2/sync/samples/pull").header("Authorization", "Bearer " + token))
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		Map<String, String> out = new HashMap<>();
		for (JsonNode s : JSON.readTree(body).get("samples")) {
			out.put(s.get("patient_identifier").asText(), s.get("uuid").asText(null));
		}
		return out;
	}

	@Test
	void unEchantillonCreeParLApplicationRecoitUnUuidStable() throws Exception {
		int site = id("INSERT INTO site (name, dhis_code, district_id) VALUES ('Site U', 'SITE-U', "
				+ "(SELECT min(id) FROM district)) RETURNING id");
		// Création par l'application (web, ancienne API) : sans uuid fourni.
		Sample created = new Sample();
		created.setPatientIdentifier("P-UUID-APPLI");
		created.setSampleNature("DBS");
		created.setSampleTypeId(id("SELECT id FROM sample_type WHERE name = 'CV'"));
		created.setSampleStatusId(id("SELECT id FROM sample_status WHERE status = 'ON_TRANSIT'"));
		created.setRequesterSiteId((long) site);
		created.setCollectionDate(new Date());
		created.setCreatedAt(new Date());
		created.setLastupdatedAt(new Date());
		created = sampleRepository.save(created);
		assertNotNull(created.getUuid(), "uuid attribué à la création");

		// Insertion hors application : valeur par défaut de la base.
		jdbc.update("INSERT INTO sample (patient_identifier, collection_date, created_at, lastupdated_at, "
				+ "sample_status_id, sample_type_id, requester_site_id, sample_nature) VALUES ('P-UUID-SCRIPT', now(), "
				+ "now(), now(), (SELECT id FROM sample_status WHERE status = 'ON_TRANSIT'), "
				+ "(SELECT id FROM sample_type WHERE name = 'CV'), " + site + ", 'DBS')", Map.of());

		Map<String, String> first = pull();
		Map<String, String> second = pull();
		assertTrue(first.size() >= 2, first.toString());
		assertEquals(first, second, "même uuid à chaque récupération");
		first.forEach((patient, uuid) -> assertNotNull(uuid, patient));
		assertEquals(created.getUuid(), first.get("P-UUID-APPLI"));
		assertEquals(jdbc.queryForObject("SELECT uuid FROM sample WHERE patient_identifier = 'P-UUID-SCRIPT'",
				Map.of(), String.class), first.get("P-UUID-SCRIPT"));
	}
}
