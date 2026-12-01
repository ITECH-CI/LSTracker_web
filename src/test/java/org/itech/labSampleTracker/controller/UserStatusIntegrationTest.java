package org.itech.labSampleTracker.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import org.itech.labSampleTracker.service_impl.UserDetailsServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.util.HtmlUtils;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Statut unique des comptes dans la liste (données et filtre) et sur la fiche
 * des utilisateurs : désactivé, sinon verrouillé, sinon mot de passe à
 * changer, sinon actif ; date et cause du verrouillage par le compteur
 * d'échecs de connexion.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
		"app.jwt.secret=bHN0cmFja2VyLWludGVncmF0aW9uLXRlc3RzLW9ubHktc2VjcmV0LWtleS1ub3QtZm9yLXByb2R1Y3Rpb24tdXNlLTAwMDE=",
		"spring.liquibase.default-schema=sample_tracker",
		"management.server.port=-1",
		"logging.file.name=",
		"lstracker.oedatarepo.enabled=false" })
@AutoConfigureMockMvc
class UserStatusIntegrationTest {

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
	private static final String PASSWORD = "Statut@2026";

	@Autowired
	MockMvc mvc;
	@Autowired
	NamedParameterJdbcTemplate jdbc;
	@Autowired
	UserDetailsServiceImpl userDetails;

	private static boolean ready;
	private static int phone = 1;

	@BeforeEach
	void accounts() {
		if (ready) {
			return;
		}
		// Les quatre cas, et une combinaison pour la priorité.
		account("stactif", true, false, false);
		account("stmotdepasse", true, false, true);
		account("stverrou", true, true, true);
		account("stdesactive", false, true, true);
		account("stcompteur", true, false, false);
		ready = true;
	}

	private void account(String login, boolean active, boolean locked, boolean reset) {
		jdbc.update("INSERT INTO app_user (login, password, phone_contact, password_reset, is_active, is_locked, "
				+ "last_name, first_name, created_at, role, user_level, user_type) VALUES (:l, :p, :ph, :reset, :active, "
				+ ":locked, 'T', 'T', now(), 'USER', 'REGION', 'AUTRE')",
				Map.of("l", login, "p", new BCryptPasswordEncoder(4).encode(PASSWORD),
						"ph", String.format("09%08d", phone++), "reset", reset, "active", active, "locked", locked));
	}

	private int id(String login) {
		return jdbc.queryForObject("SELECT id FROM app_user WHERE login = :l", Map.of("l", login), Integer.class);
	}

	private String read(MockHttpServletRequestBuilder req) throws Exception {
		return mvc.perform(req.with(user(userDetails.loadUserByUsername("admin")))).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8);
	}

	/** login vers ligne de la liste, pour un filtre de statut (null : tous). */
	private Map<String, JsonNode> list(String status) throws Exception {
		MockHttpServletRequestBuilder req = get("/appuser/data").param("length", "100").param("search_text", "st");
		if (status != null) {
			req.param("status", status);
		}
		Map<String, JsonNode> out = new HashMap<>();
		for (JsonNode row : JSON.readTree(read(req)).get("data")) {
			out.put(row.get("login").asText(), row);
		}
		return out;
	}

	@Test
	void laListeAfficheUnSeulStatutParPriorite() throws Exception {
		Map<String, JsonNode> rows = list(null);
		assertEquals("ACTIVE", rows.get("stactif").get("status").asText());
		assertEquals("Actif", rows.get("stactif").get("status_label").asText());
		assertEquals("PASSWORD_RESET", rows.get("stmotdepasse").get("status").asText());
		assertEquals("Mot de passe à changer", rows.get("stmotdepasse").get("status_label").asText());
		assertEquals("LOCKED", rows.get("stverrou").get("status").asText(), "verrouillé l'emporte");
		assertTrue(rows.get("stverrou").get("status_tooltip").asText().contains("Le cadenas le déverrouille"));
		assertEquals("DISABLED", rows.get("stdesactive").get("status").asText(), "désactivé l'emporte");
		assertEquals("Désactivé", rows.get("stdesactive").get("status_label").asText());
	}

	@Test
	void leFiltreSuitLaMemeRegle() throws Exception {
		assertEquals(java.util.Set.of("stverrou"), list("LOCKED").keySet());
		assertEquals(java.util.Set.of("stdesactive"), list("DISABLED").keySet());
		assertEquals(java.util.Set.of("stmotdepasse"), list("PASSWORD_RESET").keySet());
		assertTrue(list("ACTIVE").containsKey("stactif"));
		assertFalse(list("ACTIVE").containsKey("stverrou"));
		String page = HtmlUtils.htmlUnescape(read(get("/appuser")));
		int start = page.indexOf("id=\"filter_status\"");
		String select = page.substring(start, page.indexOf("</select>", start));
		for (String label : new String[] { "Actif", "Mot de passe à changer", "Verrouillé", "Désactivé" }) {
			assertTrue(select.contains(label), label);
		}
	}

	private String recordStatus(String login) throws Exception {
		String html = HtmlUtils.htmlUnescape(read(get("/appuser/update/" + id(login))));
		int start = html.indexOf("id=\"userStatus\"");
		assertTrue(start > 0, "statut absent de la fiche");
		return html.substring(html.lastIndexOf("<span", start), html.indexOf("</span>\n", start) + 7);
	}

	@Test
	void laFicheAfficheLeMemeStatut() throws Exception {
		assertTrue(recordStatus("stactif").contains("st-active"));
		assertTrue(recordStatus("stactif").contains(">Actif<"));
		assertTrue(recordStatus("stmotdepasse").contains("st-reset"));
		assertTrue(recordStatus("stmotdepasse").contains("Mot de passe à changer"));
		String locked = recordStatus("stverrou");
		assertTrue(locked.contains("st-locked") && locked.contains(">Verrouillé<"), locked);
		assertTrue(locked.contains("Le cadenas le déverrouille"), "infobulle");
		assertTrue(recordStatus("stdesactive").contains("st-disabled"));
		assertTrue(recordStatus("stdesactive").contains("Désactivé"));
	}

	@Test
	void leCompteurEnregistreLaDateEtLaCauseDuVerrouillage() throws Exception {
		for (int i = 0; i < 5; i++) {
			mvc.perform(formLogin("/login").user("stcompteur").password("mauvais"));
		}
		Map<String, Object> row = jdbc.queryForMap("SELECT is_locked, locked_at, lock_reason FROM app_user "
				+ "WHERE login = 'stcompteur'", Map.of());
		assertEquals(Boolean.TRUE, row.get("is_locked"));
		assertNotNull(row.get("locked_at"));
		assertEquals("LOGIN_ATTEMPTS", row.get("lock_reason"));
		String tooltip = list("LOCKED").get("stcompteur").get("status_tooltip").asText();
		assertTrue(tooltip.startsWith("Bloqué après 5 échecs de connexion consécutifs, le "), tooltip);

		// Le cadenas déverrouille et efface la cause.
		mvc.perform(post("/appuser/" + id("stcompteur") + "/toggle-lock")
				.with(user(userDetails.loadUserByUsername("admin"))).with(csrf()));
		Map<String, Object> after = jdbc.queryForMap("SELECT is_locked, locked_at, lock_reason FROM app_user "
				+ "WHERE login = 'stcompteur'", Map.of());
		assertEquals(Boolean.FALSE, after.get("is_locked"));
		assertEquals(null, after.get("locked_at"));
		assertEquals("ACTIVE", list(null).get("stcompteur").get("status").asText());
	}
}
