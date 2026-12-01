package org.itech.labSampleTracker.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.itech.labSampleTracker.security.JwtService;
import org.itech.labSampleTracker.service_impl.UserDetailsServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Référentiel des natures du prélèvement de bout en bout, sur PostgreSQL :
 * exposition dans /api_v2/meta/full (avec les natures du bilan),
 * administration sans suppression, rattachement à la synchronisation, filtre
 * et libellé dans la liste des échantillons et l'export.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
		"app.jwt.secret=bHN0cmFja2VyLWludGVncmF0aW9uLXRlc3RzLW9ubHktc2VjcmV0LWtleS1ub3QtZm9yLXByb2R1Y3Rpb24tdXNlLTAwMDE=",
		"spring.liquibase.default-schema=sample_tracker",
		"management.server.port=-1",
		"logging.file.name=",
		"lstracker.oedatarepo.enabled=false" })
@AutoConfigureMockMvc
class SampleNatureIntegrationTest {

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
	private UserDetailsServiceImpl userDetails;
	@Autowired
	private JwtService jwtService;

	private static boolean ready;
	private static int site;

	@BeforeEach
	void site() {
		if (ready) {
			return;
		}
		site = jdbc.queryForObject("INSERT INTO site (name, dhis_code, district_id) VALUES ('Site N', 'SITE-N', "
				+ "(SELECT min(id) FROM district)) RETURNING id", Map.of(), Integer.class);
		ready = true;
	}

	private RequestPostProcessor as(String login) {
		return user(userDetails.loadUserByUsername(login));
	}

	private Integer natureId(String code) {
		return jdbc.queryForObject("SELECT id FROM sample_nature WHERE code = :c", Map.of("c", code), Integer.class);
	}

	private String adminToken() {
		Map<String, Object> admin = jdbc.queryForMap("SELECT id, role FROM app_user WHERE login = 'admin'", Map.of());
		return jwtService.generateToken("admin", (String) admin.get("role"), ((Number) admin.get("id")).longValue());
	}

	private JsonNode metaFull() throws Exception {
		String body = mvc.perform(get("/api_v2/meta/full").header("Authorization", "Bearer " + adminToken()))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
		return JSON.readTree(body);
	}

	/** Un échantillon envoyé par la synchronisation mobile, avec la nature telle que saisie. */
	private Map<String, Object> push(String patient, String nature) throws Exception {
		String uuid = UUID.randomUUID().toString();
		String now = OffsetDateTime.now().minusHours(1).toString();
		Map<String, Object> item = new java.util.HashMap<>(Map.of("uuid", uuid, "patient_identifier", patient,
				"sample_type", "CV", "sample_nature", nature, "sample_status", "ON_TRANSIT", "from_site_id", site,
				"collection_date", now, "created_at", now));
		item.put("sample_conveyor", jdbc.queryForObject("SELECT id FROM app_user WHERE login = 'admin'", Map.of(),
				Integer.class));
		mvc.perform(post("/api_v2/sync/samples/push").header("Authorization", "Bearer " + adminToken())
				.contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(Map.of("samples", List.of(item)))))
				.andExpect(status().isOk());
		return jdbc.queryForMap("SELECT id, sample_nature, sample_nature_id FROM sample WHERE uuid = :u",
				Map.of("u", uuid));
	}

	@Test
	void metaFullExposeLesDeuxReferentiels() throws Exception {
		JsonNode meta = metaFull();
		JsonNode types = meta.get("sampleTypes");
		JsonNode bi = types.get(0);
		assertEquals("BI", bi.get("code").asText());
		assertEquals("Bilan Initial", bi.get("label").asText());
		assertTrue(bi.get("active").asBoolean());
		assertEquals(1, bi.get("order").asInt());
		for (int i = 1; i < types.size(); i++) {
			assertTrue(types.get(i - 1).get("order").asInt() <= types.get(i).get("order").asInt(), "tri par ordre");
		}
		JsonNode natures = meta.get("sampleNatures");
		assertEquals("DBS", natures.get(0).get("code").asText());
		assertEquals("SANG TOTAL", natures.get(1).get("code").asText());
		assertEquals("Sang total", natures.get(1).get("label").asText());
		// Les champs existants ne changent pas.
		for (String key : List.of("version", "labs", "circuits", "sites", "rejectionTypes", "circuitSites", "allLabs")) {
			assertTrue(meta.has(key), key);
		}
		assertTrue(meta.get("version").isTextual());
	}

	@Test
	void unLibelleDeNatureDuBilanVideSeReplieSurLeCode() throws Exception {
		jdbc.update("UPDATE sample_type SET description = '  ' WHERE name = 'TB'", Map.of());
		JsonNode tb = null;
		for (JsonNode t : metaFull().get("sampleTypes")) {
			if (t.get("code").asText().equals("TB")) {
				tb = t;
			}
		}
		assertEquals("TB", tb.get("label").asText());
	}

	@Test
	void administrationCreationDesactivationSansSuppression() throws Exception {
		mvc.perform(post("/samplenature/new").with(as("admin")).with(csrf()).param("code", " urine ")
				.param("label", "Urine").param("displayOrder", "10").param("isActive", "true"))
				.andExpect(status().is3xxRedirection());
		Integer urine = natureId("URINE");

		// Code en double refusé.
		mvc.perform(post("/samplenature/new").with(as("admin")).with(csrf()).param("code", "Urine")
				.param("label", "Autre urine").param("isActive", "true")).andExpect(status().is3xxRedirection());
		assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM sample_nature WHERE code = 'URINE'", Map.of(),
				Integer.class));

		mvc.perform(post("/samplenature/" + urine + "/deactivate").with(as("admin")).with(csrf()))
				.andExpect(status().is3xxRedirection());
		JsonNode urineMeta = null;
		for (JsonNode n : metaFull().get("sampleNatures")) {
			if (n.get("code").asText().equals("URINE")) {
				urineMeta = n;
			}
		}
		assertFalse(urineMeta.get("active").asBoolean(), "désactivée mais toujours exposée");

		// Aucune suppression possible.
		int status = mvc.perform(post("/samplenature/delete/" + urine).with(as("admin")).with(csrf())).andReturn()
				.getResponse().getStatus();
		assertTrue(status == 404 || status == 405, "statut " + status);

		String page = mvc.perform(get("/samplenature").with(as("admin"))).andExpect(status().isOk()).andReturn()
				.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
		assertTrue(page.contains("Urine") && page.contains("Désactivée"));
	}

	@Test
	void laSynchronisationRattacheLaNatureEtGardeUnTexteInconnu() throws Exception {
		Map<String, Object> plasma = push("P-NAT-PLASMA", "plasma");
		assertEquals(natureId("PLASMA"), plasma.get("sample_nature_id"));
		assertEquals("plasma", plasma.get("sample_nature"), "texte saisi conservé");

		Map<String, Object> autre = push("P-NAT-AUTRE", "Autre");
		assertEquals(natureId("AUTRE"), autre.get("sample_nature_id"));

		Map<String, Object> inconnue = push("P-NAT-INCONNUE", "Sang veineux");
		assertNull(inconnue.get("sample_nature_id"));
		assertEquals("Sang veineux", inconnue.get("sample_nature"));
		assertTrue(jdbc.queryForList("SELECT value FROM sample_nature_unrecognized", Map.of(), String.class)
				.contains("Sang veineux"));
	}

	@Test
	void listeEtExportFiltrentEtAffichentLeLibelle() throws Exception {
		push("P-LIST-PLASMA", "PLASMA");
		push("P-LIST-DBS", "DBS");
		push("P-LIST-INCONNUE", "Liquide pleural");
		Integer plasma = natureId("PLASMA");

		String list = mvc.perform(get("/sample/data").with(as("admin")).param("length", "200")
				.param("sample_nature", String.valueOf(plasma))).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
		assertTrue(list.contains("P-LIST-PLASMA"));
		assertFalse(list.contains("P-LIST-DBS"));
		assertTrue(list.contains("\"sample_nature\":\"Plasma\""), "libellé du référentiel");

		String all = mvc.perform(get("/sample/data").with(as("admin")).param("length", "200")
				.param("search_text", "P-LIST-INCONNUE")).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
		assertTrue(all.contains("\"sample_nature\":\"Liquide pleural\""), "texte non reconnu affiché tel quel");

		DateTimeFormatter f = DateTimeFormatter.ofPattern("dd/MM/yyyy");
		String csv = mvc.perform(get("/sample/csv").with(as("admin")).param("sample_nature", String.valueOf(plasma))
				.param("start", LocalDate.now().minusDays(2).format(f)).param("end", LocalDate.now().format(f)))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
		assertTrue(csv.contains("P-LIST-PLASMA"), csv);
		assertFalse(csv.contains("P-LIST-DBS"));
		assertTrue(csv.contains("Plasma"));
	}

	@Test
	void lExportFiltreSurLIdentifiantPatient() throws Exception {
		push("P-EXPORT-CHERCHE", "DBS");
		push("P-EXPORT-AUTRE", "DBS");
		DateTimeFormatter f = DateTimeFormatter.ofPattern("dd/MM/yyyy");
		String csv = mvc.perform(get("/sample/csv").with(as("admin")).param("patient_identifier", "EXPORT-CHERCHE")
				.param("start", LocalDate.now().minusDays(2).format(f)).param("end", LocalDate.now().format(f)))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
		assertTrue(csv.contains("P-EXPORT-CHERCHE"), csv);
		assertFalse(csv.contains("P-EXPORT-AUTRE"));
	}

	@Test
	void laListeProposeLeReferentielCommeFiltre() throws Exception {
		String page = mvc.perform(get("/sample").with(as("admin"))).andExpect(status().isOk()).andReturn()
				.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
		int start = page.indexOf("id=\"select_nature\"");
		String select = page.substring(start, page.indexOf("</select>", start));
		assertTrue(select.contains("value=\"" + natureId("SANG TOTAL") + "\""));
		assertTrue(select.contains("Sang total"));
	}
}
