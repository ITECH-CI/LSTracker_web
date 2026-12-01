package org.itech.labSampleTracker.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import org.itech.labSampleTracker.security.JwtService;
import org.itech.labSampleTracker.service_impl.UserDetailsServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Contrôle serveur des étapes par profil, sur PostgreSQL : chaque étape et
 * chaque profil, par la synchronisation mobile (refus par échantillon, sans
 * faire échouer le lot) et par l'ancienne API.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
		"app.jwt.secret=bHN0cmFja2VyLWludGVncmF0aW9uLXRlc3RzLW9ubHktc2VjcmV0LWtleS1ub3QtZm9yLXByb2R1Y3Rpb24tdXNlLTAwMDE=",
		"spring.liquibase.default-schema=sample_tracker",
		"management.server.port=-1",
		"logging.file.name=",
		"lstracker.oedatarepo.enabled=false" })
@AutoConfigureMockMvc
class TransitionControlIntegrationTest {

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

	/**
	 * Comptes de test : login, rôle, type. Les comptes au rôle USER tiennent
	 * leur profil du type (convoyeurs et biologistes non encore repris).
	 */
	private static final Map<String, String[]> ACCOUNTS = Map.of(
			"convoyeur", new String[] { "USER", "CONVOYEUR" },
			"labo", new String[] { "BIOLOGISTE", "BIOLOGISTE" },
			"userlabo", new String[] { "USER", "BIOLOGISTE" },
			"consultation", new String[] { "USER", "AUTRE" },
			"sanstype", new String[] { "USER", null },
			"administrateur", new String[] { "ADMIN", "AUTRE" });

	@Autowired
	private MockMvc mvc;
	@Autowired
	private NamedParameterJdbcTemplate jdbc;
	@Autowired
	private JwtService jwtService;
	@Autowired
	private UserDetailsServiceImpl userDetails;
	private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);

	private static boolean ready;
	private static int site, lab, rejectionType;

	@BeforeEach
	void referential() {
		if (ready) {
			return;
		}
		site = id("INSERT INTO site (name, dhis_code, district_id) VALUES ('Site T', 'SITE-T', "
				+ "(SELECT min(id) FROM district)) RETURNING id");
		lab = id("INSERT INTO lab (lab_name, lab_type, district_id, created_at) VALUES ('Labo T', 'DISTRICT', "
				+ "(SELECT min(id) FROM district), now()) RETURNING id");
		rejectionType = id("SELECT min(id) FROM sample_rejection_type");
		int phone = 1;
		for (Map.Entry<String, String[]> a : ACCOUNTS.entrySet()) {
			jdbc.update("INSERT INTO app_user (login, password, phone_contact, password_reset, is_active, is_locked, "
					+ "last_name, first_name, created_at, role, user_level, user_type) VALUES (:l, :p, :ph, false, true, "
					+ "false, 'T', 'T', now(), :r, 'CENTRAL', :t)",
					new org.springframework.jdbc.core.namedparam.MapSqlParameterSource().addValue("l", a.getKey())
							.addValue("p", encoder.encode("x")).addValue("ph", String.format("06%08d", phone++))
							.addValue("r", a.getValue()[0]).addValue("t", a.getValue()[1]));
		}
		ready = true;
	}

	private int id(String sql) {
		return jdbc.queryForObject(sql, Map.of(), Integer.class);
	}

	private static String at(int minutesAgo) {
		return OffsetDateTime.now().minusMinutes(minutesAgo).toString();
	}

	/** État complet d'un échantillon collecté, tel que le mobile l'envoie. */
	private Map<String, Object> collected(String uuid) {
		Map<String, Object> it = new HashMap<>();
		it.put("uuid", uuid);
		it.put("patient_identifier", "P-" + uuid.substring(0, 8));
		it.put("sample_type", "CV");
		it.put("sample_nature", "DBS");
		it.put("sample_status", "ON_TRANSIT");
		it.put("from_site_id", site);
		it.put("destination_lab_id", lab);
		it.put("collection_date", at(240));
		it.put("created_at", at(240));
		it.put("sample_conveyor", id("SELECT id FROM app_user WHERE login = 'admin'"));
		return it;
	}

	/** Étapes à contrôler : modifications de l'état complet. */
	enum Transition {
		COLLECTE(false), DEPOT(false), RECUPERATION_RESULTATS(false), REMISE_RESULTATS(false), ACCEPTATION(true),
		REJET(true), FIN_ANALYSE(true), ANALYSE_ECHOUEE(true), RESULTAT_PRET(true);

		final boolean laboratory;

		Transition(boolean laboratory) {
			this.laboratory = laboratory;
		}
	}

	private void apply(Transition t, Map<String, Object> it) {
		switch (t) {
		case COLLECTE -> {
		}
		case DEPOT -> {
			it.put("sample_status", "RECEIVED_AT_DISTRICT_LAB");
			it.put("delivered_date", at(120));
			it.put("delivered_lab_id", lab);
		}
		case RECUPERATION_RESULTATS -> {
			it.put("sample_status", "RESULT_COLLECTED");
			it.put("result_collection_date", at(30));
		}
		case REMISE_RESULTATS -> {
			it.put("sample_status", "RESULT_ON_SITE");
			it.put("result_delivered_date", at(10));
		}
		case ACCEPTATION -> {
			it.put("sample_status", "ACCEPTED_AT_DISTRICT_LAB");
			it.put("accepted_date", at(100));
			it.put("lab_number", "LN-" + it.get("uuid").toString().substring(0, 6));
		}
		case REJET -> {
			it.put("sample_status", "NON_CONFORM");
			it.put("rejection_type_id", rejectionType);
			it.put("rejection_comment", "Tube vide");
			it.put("rejection_date", at(90));
		}
		case FIN_ANALYSE -> {
			it.put("sample_status", "ANALYSIS_DONE");
			it.put("analysis_completed_date", at(60));
		}
		case ANALYSE_ECHOUEE -> it.put("sample_status", "ANALYSIS_FAILED");
		case RESULTAT_PRET -> it.put("analysis_released_date", at(50));
		}
	}

	private String token(String login) {
		Map<String, Object> u = jdbc.queryForMap("SELECT id, role FROM app_user WHERE login = :l", Map.of("l", login));
		return jwtService.generateToken(login, (String) u.get("role"), ((Number) u.get("id")).longValue());
	}

	private JsonNode push(String login, List<Map<String, Object>> items) throws Exception {
		MockHttpServletResponse r = mvc.perform(post("/api_v2/sync/samples/push")
				.header("Authorization", "Bearer " + token(login)).contentType(MediaType.APPLICATION_JSON)
				.content(JSON.writeValueAsString(Map.of("samples", items)))).andReturn().getResponse();
		assertEquals(200, r.getStatus(), r.getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
		return JSON.readTree(r.getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
	}

	private String status(String uuid) {
		List<String> s = jdbc.queryForList("SELECT ss.status FROM sample s JOIN sample_status ss "
				+ "ON ss.id = s.sample_status_id WHERE s.uuid = :u", Map.of("u", uuid), String.class);
		return s.isEmpty() ? null : s.get(0);
	}

	static Stream<Arguments> matrix() {
		List<Arguments> out = new ArrayList<>();
		for (Transition t : Transition.values()) {
			out.add(Arguments.of("convoyeur", t, !t.laboratory));
			out.add(Arguments.of("labo", t, t.laboratory));
			out.add(Arguments.of("userlabo", t, t.laboratory));
			out.add(Arguments.of("consultation", t, false));
			out.add(Arguments.of("sanstype", t, false));
			out.add(Arguments.of("administrateur", t, true));
		}
		return out.stream();
	}

	@ParameterizedTest(name = "{0} / {1} -> permis : {2}")
	@MethodSource("matrix")
	void synchronisationChaqueEtapeChaqueProfil(String login, Transition t, boolean allowed) throws Exception {
		String uuid = UUID.randomUUID().toString();
		Map<String, Object> item = collected(uuid);
		if (t != Transition.COLLECTE) {
			JsonNode base = push("admin", List.of(collected(uuid)));
			assertEquals(1, base.get("mapped").size(), "échantillon de départ");
			apply(t, item);
		}
		String statusBefore = status(uuid);

		JsonNode r = push(login, List.of(item));
		if (allowed) {
			assertEquals(1, r.get("mapped").size(), r.toString());
			assertEquals(0, r.get("rejected").size(), r.toString());
		} else {
			assertEquals(0, r.get("mapped").size(), r.toString());
			JsonNode refused = r.get("rejected").get(0);
			assertEquals(uuid, refused.get("uuid").asText());
			assertEquals("TRANSITION_NOT_ALLOWED", refused.get("code").asText());
			assertTrue(refused.get("message").asText().startsWith(
					t.laboratory ? "Étape réservée au laboratoire" : "Étape réservée au convoyeur"), refused.toString());
			assertEquals(statusBefore, status(uuid), "échantillon inchangé");
		}
	}

	@Test
	void unRefusNeFaitPasEchouerLeLot() throws Exception {
		String refused = UUID.randomUUID().toString();
		push("admin", List.of(collected(refused)));
		Map<String, Object> acceptance = collected(refused);
		apply(Transition.ACCEPTATION, acceptance);
		String created = UUID.randomUUID().toString();

		JsonNode r = push("convoyeur", List.of(acceptance, collected(created)));
		assertEquals(1, r.get("mapped").size());
		assertEquals(created, r.get("mapped").get(0).get("uuid").asText());
		assertEquals(1, r.get("rejected").size());
		assertEquals(refused, r.get("rejected").get(0).get("uuid").asText());
		assertEquals("ON_TRANSIT", status(refused));
		assertEquals("ON_TRANSIT", status(created));
	}

	@Test
	void leDepotNeSeModifiePlusApresReception() throws Exception {
		String uuid = UUID.randomUUID().toString();
		Map<String, Object> item = collected(uuid);
		apply(Transition.DEPOT, item);
		push("convoyeur", List.of(item));
		apply(Transition.ACCEPTATION, item);
		push("labo", List.of(item));

		item.put("delivered_date", at(110));
		JsonNode r = push("convoyeur", List.of(item));
		assertEquals(1, r.get("rejected").size(), r.toString());
		assertTrue(r.get("rejected").get(0).get("message").asText().contains("réceptionné"));
		assertEquals(1, push("administrateur", List.of(item)).get("mapped").size(), "l'administrateur corrige");
	}

	@Test
	void uneCopiePerimeeNEffacePasLesDonneesDuLaboratoire() throws Exception {
		String uuid = UUID.randomUUID().toString();
		Map<String, Object> item = collected(uuid);
		push("convoyeur", List.of(item));
		Map<String, Object> accepted = new HashMap<>(item);
		apply(Transition.ACCEPTATION, accepted);
		push("labo", List.of(accepted));

		// Le convoyeur renvoie sa copie sans les données d'acceptation.
		Map<String, Object> stale = new HashMap<>(item);
		stale.put("sample_status", "ACCEPTED_AT_DISTRICT_LAB");
		JsonNode r = push("convoyeur", List.of(stale));
		assertEquals(1, r.get("mapped").size(), r.toString());
		Map<String, Object> row = jdbc.queryForMap(
				"SELECT accepted_at_lab_date, lab_number FROM sample WHERE uuid = :u", Map.of("u", uuid));
		assertNotNull(row.get("accepted_at_lab_date"), "date d'acceptation gardée");
		assertEquals(accepted.get("lab_number"), row.get("lab_number"));
	}

	@Test
	void unProfilDeConsultationNationalNeSynchronisePas() throws Exception {
		jdbc.update("INSERT INTO app_user (login, password, phone_contact, password_reset, is_active, is_locked, "
				+ "last_name, first_name, created_at, role, user_level, user_type) VALUES ('pilotage', 'x', "
				+ "'0699999999', false, true, false, 'T', 'T', now(), 'MANAGER', 'CENTRAL', 'AUTRE') "
				+ "ON CONFLICT DO NOTHING", Map.of());
		int code = mvc.perform(post("/api_v2/sync/samples/push").header("Authorization", "Bearer " + token("pilotage"))
				.contentType(MediaType.APPLICATION_JSON)
				.content(JSON.writeValueAsString(Map.of("samples", List.of(collected(UUID.randomUUID().toString()))))))
				.andReturn().getResponse().getStatus();
		assertEquals(403, code);
	}

	/** Ancienne API : point d'accès, étape. */
	static Stream<Arguments> legacy() {
		Map<String, Boolean> endpoints = new java.util.LinkedHashMap<>();
		endpoints.put("collect_sample_on_site", false);
		endpoints.put("collect_sample_at_hub", false);
		endpoints.put("deliver_sample_at_hub", false);
		endpoints.put("deliver_sample_at_lab", false);
		endpoints.put("collect_result", false);
		endpoints.put("deliver_result", false);
		endpoints.put("delete_sample/999999", false);
		endpoints.put("accept_sample_at_hub", true);
		endpoints.put("accept_sample_at_lab", true);
		endpoints.put("reject_sample", true);
		endpoints.put("analysis_done", true);
		endpoints.put("analysis_failed", true);
		endpoints.put("transfer_sample", true);
		List<Arguments> out = new ArrayList<>();
		endpoints.forEach((endpoint, laboratory) -> {
			out.add(Arguments.of("convoyeur", endpoint, !laboratory));
			out.add(Arguments.of("labo", endpoint, laboratory));
			out.add(Arguments.of("userlabo", endpoint, laboratory));
			out.add(Arguments.of("consultation", endpoint, false));
			out.add(Arguments.of("sanstype", endpoint, false));
			out.add(Arguments.of("administrateur", endpoint, true));
		});
		return out.stream();
	}

	@ParameterizedTest(name = "ancienne API {1} par {0} -> permis : {2}")
	@MethodSource("legacy")
	void ancienneApiChaqueEtapeChaqueProfil(String login, String endpoint, boolean allowed) throws Exception {
		MockHttpServletResponse r = mvc.perform(post("/api/tracker/" + endpoint)
				.with(user(userDetails.loadUserByUsername(login))).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn().getResponse();
		if (allowed) {
			assertNotEquals(403, r.getStatus(), r.getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
		} else {
			assertEquals(403, r.getStatus());
			assertTrue(r.getContentAsString(java.nio.charset.StandardCharsets.UTF_8).contains("Étape réservée"), r.getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
		}
	}

	private Map<String, Object> row(String uuid) {
		return jdbc.queryForMap("SELECT ss.status, s.accepted_at_lab_date, s.lab_number, s.deliver_at_lab_date, "
				+ "s.result_collection_date, s.result_delivery_date, s.collection_end_mileage FROM sample s "
				+ "JOIN sample_status ss ON ss.id = s.sample_status_id WHERE s.uuid = :u", Map.of("u", uuid));
	}

	@Test
	void unConvoyeurQuiRenvoieTransmisApresLAcceptationNeFaitPasReculer() throws Exception {
		String uuid = UUID.randomUUID().toString();
		Map<String, Object> deposited = collected(uuid);
		apply(Transition.DEPOT, deposited);
		push("convoyeur", List.of(deposited));
		Map<String, Object> accepted = new HashMap<>(deposited);
		apply(Transition.ACCEPTATION, accepted);
		push("labo", List.of(accepted));
		Map<String, Object> before = row(uuid);

		// Copie du téléphone restée à « Transmis », avec un kilométrage saisi.
		Map<String, Object> stale = new HashMap<>(deposited);
		stale.put("end_mileage", 42);
		JsonNode r = push("convoyeur", List.of(stale));
		assertEquals(1, r.get("mapped").size(), r.toString());
		assertEquals(0, r.get("rejected").size(), "aucun refus");
		Map<String, Object> after = row(uuid);
		assertEquals("ACCEPTED_AT_DISTRICT_LAB", after.get("status"));
		assertEquals(before.get("accepted_at_lab_date"), after.get("accepted_at_lab_date"));
		assertEquals(before.get("lab_number"), after.get("lab_number"));
		assertEquals(42, after.get("collection_end_mileage"), "les autres champs sont appliqués");
	}

	@Test
	void unConvoyeurQuiRenvoieResultatsRecuperesApresLaRemiseNeFaitPasReculer() throws Exception {
		String uuid = UUID.randomUUID().toString();
		Map<String, Object> collectedResults = collected(uuid);
		apply(Transition.RECUPERATION_RESULTATS, collectedResults);
		push("convoyeur", List.of(collectedResults));
		Map<String, Object> delivered = new HashMap<>(collectedResults);
		apply(Transition.REMISE_RESULTATS, delivered);
		push("convoyeur", List.of(delivered));
		Map<String, Object> before = row(uuid);

		JsonNode r = push("convoyeur", List.of(collectedResults));
		assertEquals(1, r.get("mapped").size(), r.toString());
		assertEquals(0, r.get("rejected").size());
		Map<String, Object> after = row(uuid);
		assertEquals("RESULT_ON_SITE", after.get("status"));
		assertNotNull(after.get("result_delivery_date"));
		assertEquals(before.get("result_delivery_date"), after.get("result_delivery_date"));
	}

	@Test
	void ancienneApiPasDeReculDeStatut() throws Exception {
		String uuid = UUID.randomUUID().toString();
		Map<String, Object> accepted = collected(uuid);
		apply(Transition.ACCEPTATION, accepted);
		push("administrateur", List.of(accepted));
		int sampleId = jdbc.queryForObject("SELECT id FROM sample WHERE uuid = :u", Map.of("u", uuid), Integer.class);

		mvc.perform(post("/api/tracker/deliver_sample_at_lab").with(user(userDetails.loadUserByUsername("convoyeur")))
				.with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"sampleId\":" + sampleId + ",\"labId\":" + lab + ",\"collectionEndMileage\":7}"))
				.andReturn();
		assertEquals("ACCEPTED_AT_DISTRICT_LAB", status(uuid));
	}

	@Test
	void ancienneApiDepotFigeApresReception() throws Exception {
		String uuid = UUID.randomUUID().toString();
		Map<String, Object> received = collected(uuid);
		apply(Transition.DEPOT, received);
		apply(Transition.ACCEPTATION, received);
		push("administrateur", List.of(received));
		Map<String, Object> before = jdbc.queryForMap("SELECT id, deliver_at_lab_date, reference_lab_id FROM sample "
				+ "WHERE uuid = :u", Map.of("u", uuid));
		int otherLab = id("INSERT INTO lab (lab_name, lab_type, district_id, created_at) VALUES ('Autre labo', "
				+ "'DISTRICT', (SELECT min(id) FROM district), now()) RETURNING id");

		mvc.perform(post("/api/tracker/deliver_sample_at_lab").with(user(userDetails.loadUserByUsername("convoyeur")))
				.with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"sampleId\":" + before.get("id")
						+ ",\"labId\":" + otherLab + ",\"collectionEndMileage\":7}"))
				.andReturn();
		Map<String, Object> after = jdbc.queryForMap("SELECT deliver_at_lab_date, reference_lab_id, "
				+ "collection_end_mileage FROM sample WHERE uuid = :u", Map.of("u", uuid));
		assertEquals("ACCEPTED_AT_DISTRICT_LAB", status(uuid));
		assertEquals(before.get("deliver_at_lab_date"), after.get("deliver_at_lab_date"), "date de dépôt gardée");
		assertEquals(before.get("reference_lab_id"), after.get("reference_lab_id"), "labo de dépôt gardé");
		assertEquals(7, after.get("collection_end_mileage"), "le reste est appliqué");
	}

	@Test
	void apresLAcceptationAuLaboRelaisLeDepotAuLaboResteOuvert() throws Exception {
		String uuid = UUID.randomUUID().toString();
		Map<String, Object> item = collected(uuid);
		push("convoyeur", List.of(item));
		jdbc.update("UPDATE sample SET sample_status_id = (SELECT id FROM sample_status WHERE status = 'ACCEPTED_AT_HUB'), "
				+ "accepted_at_hub_date = now() - interval '3 hours' WHERE uuid = :u", Map.of("u", uuid));
		item.put("sample_status", "ACCEPTED_AT_HUB");
		apply(Transition.DEPOT, item);
		JsonNode r = push("convoyeur", List.of(item));
		assertEquals(1, r.get("mapped").size(), r.toString());
		assertEquals("RECEIVED_AT_DISTRICT_LAB", status(uuid));
	}
}
