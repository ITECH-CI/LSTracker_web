package org.itech.labSampleTracker.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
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
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Fenêtre de saisie des dates (ici 10 jours), sur PostgreSQL : stricte à la
 * modification web, tolérante à la synchronisation (seules les dates
 * impossibles sont refusées, les dates anciennes sont inscrites dans la
 * liste des dates à vérifier), valeur exposée dans /api_v2/meta/full.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
		"app.jwt.secret=bHN0cmFja2VyLWludGVncmF0aW9uLXRlc3RzLW9ubHktc2VjcmV0LWtleS1ub3QtZm9yLXByb2R1Y3Rpb24tdXNlLTAwMDE=",
		"spring.liquibase.default-schema=sample_tracker",
		"management.server.port=-1",
		"logging.file.name=",
		"lstracker.oedatarepo.enabled=false",
		"lstracker.saisie.fenetre-jours=10" })
@AutoConfigureMockMvc
class DateWindowIntegrationTest {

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
	private static final DateTimeFormatter FORM = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");

	@Autowired
	private MockMvc mvc;
	@Autowired
	private NamedParameterJdbcTemplate jdbc;
	@Autowired
	private UserDetailsServiceImpl userDetails;
	@Autowired
	private JwtService jwtService;

	private static boolean ready;
	private static int site, admin;

	@BeforeEach
	void referential() {
		if (ready) {
			return;
		}
		site = jdbc.queryForObject("INSERT INTO site (name, dhis_code, district_id) VALUES ('Site D', 'SITE-D', "
				+ "(SELECT min(id) FROM district)) RETURNING id", Map.of(), Integer.class);
		admin = jdbc.queryForObject("SELECT id FROM app_user WHERE login = 'admin'", Map.of(), Integer.class);
		ready = true;
	}

	private String token() {
		String role = jdbc.queryForObject("SELECT role FROM app_user WHERE id = :id", Map.of("id", admin), String.class);
		return jwtService.generateToken("admin", role, (long) admin);
	}

	private JsonNode push(Map<String, Object> item) throws Exception {
		String body = mvc.perform(post("/api_v2/sync/samples/push").header("Authorization", "Bearer " + token())
				.contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(Map.of("samples", List.of(item)))))
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		return JSON.readTree(body);
	}

	private Map<String, Object> item(String uuid, OffsetDateTime collection) {
		Map<String, Object> it = new HashMap<>();
		it.put("uuid", uuid);
		it.put("patient_identifier", "P-" + uuid.substring(0, 8));
		it.put("sample_type", "CV");
		it.put("sample_nature", "DBS");
		it.put("sample_status", "ON_TRANSIT");
		it.put("from_site_id", site);
		it.put("collection_date", collection.toString());
		it.put("created_at", OffsetDateTime.now().toString());
		it.put("sample_conveyor", admin);
		return it;
	}

	private int reviews(String uuid) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM sample_date_review r JOIN sample s ON s.id = r.sample_id "
				+ "WHERE s.uuid = :u", Map.of("u", uuid), Integer.class);
	}

	@Test
	void metaFullExposeLaFenetre() throws Exception {
		String body = mvc.perform(get("/api_v2/meta/full").header("Authorization", "Bearer " + token())).andReturn()
				.getResponse().getContentAsString(StandardCharsets.UTF_8);
		assertEquals(10, JSON.readTree(body).get("entryWindowDays").asInt());
	}

	@Test
	void synchronisationDateAncienneAccepteeEtInscriteAVerifier() throws Exception {
		String uuid = UUID.randomUUID().toString();
		Map<String, Object> it = item(uuid, OffsetDateTime.now().minusDays(41));
		it.put("pickup_date", OffsetDateTime.now().minusDays(40).toString());
		JsonNode r = push(it);
		assertEquals(1, r.get("mapped").size(), r.toString());
		assertEquals(0, r.get("rejected").size());
		assertEquals(1, reviews(uuid));
		Map<String, Object> review = jdbc.queryForMap("SELECT step, reason, window_days FROM sample_date_review r "
				+ "JOIN sample s ON s.id = r.sample_id WHERE s.uuid = :u", Map.of("u", uuid));
		assertEquals("collecte", review.get("step"));
		assertEquals("OUTSIDE_WINDOW", review.get("reason"));
		assertEquals(10, review.get("window_days"));

		// Renvoi identique : rien de nouveau à vérifier.
		assertEquals(1, push(it).get("mapped").size());
		assertEquals(1, reviews(uuid));
	}

	@Test
	void synchronisationDatePrelevementAncienneAccepteeSansInscription() throws Exception {
		// Date clinique : un DBS peut attendre longtemps au site avant la collecte.
		String uuid = UUID.randomUUID().toString();
		Map<String, Object> it = item(uuid, OffsetDateTime.now().minusDays(200));
		it.put("pickup_date", OffsetDateTime.now().minusHours(2).toString());
		JsonNode r = push(it);
		assertEquals(1, r.get("mapped").size(), r.toString());
		assertEquals(0, reviews(uuid));
	}

	@Test
	void synchronisationPrelevementApresLaCollecteRefuse() throws Exception {
		String uuid = UUID.randomUUID().toString();
		Map<String, Object> it = item(uuid, OffsetDateTime.now().minusHours(1));
		it.put("pickup_date", OffsetDateTime.now().minusHours(5).toString());
		JsonNode r = push(it);
		assertEquals(0, r.get("mapped").size());
		assertEquals("DATE_OUT_OF_WINDOW", r.get("rejected").get(0).get("code").asText());
		assertTrue(r.get("rejected").get(0).get("message").asText().contains("postérieure à la date de collecte"));
	}

	@Test
	void synchronisationDateDansLaFenetreSansInscription() throws Exception {
		String uuid = UUID.randomUUID().toString();
		assertEquals(1, push(item(uuid, OffsetDateTime.now().minusDays(3))).get("mapped").size());
		assertEquals(0, reviews(uuid));
	}

	@Test
	void synchronisationDatesImpossiblesRefusees() throws Exception {
		String future = UUID.randomUUID().toString();
		JsonNode r = push(item(future, OffsetDateTime.now().plusDays(2)));
		assertEquals(0, r.get("mapped").size());
		assertEquals("DATE_OUT_OF_WINDOW", r.get("rejected").get(0).get("code").asText());
		assertTrue(r.get("rejected").get(0).get("message").asText().endsWith("est dans le futur."));
		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM sample WHERE uuid = :u", Map.of("u", future),
				Integer.class));

		String tooOld = UUID.randomUUID().toString();
		JsonNode old = push(item(tooOld, OffsetDateTime.parse("2023-11-15T10:00:00Z")));
		assertEquals("DATE_OUT_OF_WINDOW", old.get("rejected").get(0).get("code").asText());
		assertTrue(old.get("rejected").get(0).get("message").asText().contains("1er janvier 2024"));

		// Tolérance de 24 heures sur les horloges des téléphones.
		Map<String, Object> clock = item(UUID.randomUUID().toString(), OffsetDateTime.now().minusHours(1));
		clock.put("pickup_date", OffsetDateTime.now().plusHours(20).toString());
		assertEquals(1, push(clock).get("mapped").size());
	}

	@Test
	void uneDateAncienneDejaEnregistreeNEstPasReprocheeAuRenvoi() throws Exception {
		String uuid = UUID.randomUUID().toString();
		Map<String, Object> it = item(uuid, OffsetDateTime.now().minusDays(40));
		push(it);
		// Donnée existante devenue impossible (avant 2024) : un renvoi qui ne la change pas passe.
		jdbc.update("UPDATE sample SET collection_date = '2023-06-01 10:00' WHERE uuid = :u", Map.of("u", uuid));
		it.put("collection_date", "2023-06-01T10:00:00Z");
		it.put("sample_status", "RECEIVED_AT_DISTRICT_LAB");
		it.put("delivered_date", OffsetDateTime.now().minusHours(2).toString());
		JsonNode r = push(it);
		assertEquals(1, r.get("mapped").size(), r.toString());
	}

	/** Échantillon existant, collecté il y a 20 jours (hors fenêtre de 10 jours). */
	private int oldSample() {
		return jdbc.queryForObject("INSERT INTO sample (patient_identifier, collection_date, created_at, "
				+ "lastupdated_at, sample_status_id, sample_type_id, requester_site_id, sample_nature) VALUES "
				+ "('P-WEB', date_trunc('minute', now() - interval '20 days'), now(), now(), "
				+ "(SELECT id FROM sample_status WHERE status = 'ON_TRANSIT'), "
				+ "(SELECT id FROM sample_type WHERE name = 'CV'), " + site + ", 'DBS') RETURNING id",
				Map.of(), Integer.class);
	}

	private String editForm(int id, Map<String, String> changes) throws Exception {
		Map<String, Object> s = jdbc.queryForMap("SELECT sample_type_id, sample_status_id, requester_site_id, "
				+ "collection_date FROM sample WHERE id = :id", Map.of("id", id));
		Map<String, String> form = new java.util.LinkedHashMap<>();
		form.put("id", String.valueOf(id));
		form.put("patientIdentifier", "P-WEB");
		form.put("sampleTypeId", s.get("sample_type_id").toString());
		form.put("sampleStatusId", s.get("sample_status_id").toString());
		form.put("requesterSiteId", s.get("requester_site_id").toString());
		form.put("collectionDate", ((java.sql.Timestamp) s.get("collection_date")).toLocalDateTime().format(FORM));
		form.put("createdAt", LocalDateTime.now().minusDays(20).format(FORM));
		form.put("lastupdatedAt", LocalDateTime.now().minusDays(1).format(FORM));
		form.putAll(changes); // une valeur modifiée remplace celle du formulaire
		var req = post("/sample/update/" + id).with(user(userDetails.loadUserByUsername("admin"))).with(csrf());
		form.forEach(req::param);
		return mvc.perform(req).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
	}

	@Test
	void webUneDateAncienneInchangeeNEmpechePasLaModification() throws Exception {
		int id = oldSample();
		String page = editForm(id, Map.of("labNumber", "LN-WEB-1"));
		assertTrue(page.contains("Échantillon modifié avec succès"), "modification refusée");
		assertEquals("LN-WEB-1", jdbc.queryForObject("SELECT lab_number FROM sample WHERE id = :id", Map.of("id", id),
				String.class));
	}

	@Test
	void webDatePrelevementAncienneAccepteeMaisPasApresLaCollecte() throws Exception {
		int id = oldSample();
		String page = editForm(id, Map.of("collectionDate", LocalDateTime.now().minusDays(90).format(FORM)));
		assertTrue(page.contains("Échantillon modifié avec succès"), "prélèvement ancien refusé");

		jdbc.update("UPDATE sample SET pickup_date = now() - interval '10 days' WHERE id = :id", Map.of("id", id));
		String after = editForm(id, Map.of("collectionDate", LocalDateTime.now().minusDays(5).format(FORM)));
		assertTrue(after.contains("postérieure à la date de collecte"), "message absent");
	}

	@Test
	void webUneDateSaisieHorsFenetreEstRefusee() throws Exception {
		int id = oldSample();
		String page = editForm(id, Map.of("analysisCompletedDate", LocalDateTime.now().minusDays(15).format(FORM)));
		assertTrue(page.contains("antérieure à la fenêtre de saisie de 10 jours"), "message absent");
		assertNull(jdbc.queryForObject("SELECT analysis_completed_date FROM sample WHERE id = :id", Map.of("id", id),
				java.sql.Timestamp.class));

		String future = editForm(id, Map.of("analysisCompletedDate", LocalDateTime.now().plusDays(1).format(FORM)));
		assertTrue(future.contains("est dans le futur"));

		String ok = editForm(id, Map.of("analysisCompletedDate", LocalDateTime.now().minusDays(2).format(FORM)));
		assertTrue(ok.contains("Échantillon modifié avec succès"));
		assertFalse(ok.contains("fenêtre de saisie"));
	}
}
