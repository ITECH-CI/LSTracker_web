package org.itech.labSampleTracker.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.itech.labSampleTracker.service_impl.UserDetailsServiceImpl;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.util.HtmlUtils;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Erreurs des formulaires d'utilisateur, telles que la page les affiche : le
 * message de chaque champ, sous le champ et en résumé, jamais la description
 * technique de Spring (« Field error in object… »).
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
		"app.jwt.secret=bHN0cmFja2VyLWludGVncmF0aW9uLXRlc3RzLW9ubHktc2VjcmV0LWtleS1ub3QtZm9yLXByb2R1Y3Rpb24tdXNlLTAwMDE=",
		"spring.liquibase.default-schema=sample_tracker",
		"management.server.port=-1",
		"logging.file.name=",
		"lstracker.oedatarepo.enabled=false" })
@AutoConfigureMockMvc
class UserFormErrorsIntegrationTest {

	@Container
	static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:14")
			.withInitScript("testcontainers/create-schema.sql");

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", () -> PG.getJdbcUrl() + "&currentSchema=sample_tracker");
		registry.add("spring.datasource.username", PG::getUsername);
		registry.add("spring.datasource.password", PG::getPassword);
	}

	@Autowired
	MockMvc mvc;
	@Autowired
	UserDetailsServiceImpl userDetails;
	@Autowired
	NamedParameterJdbcTemplate jdbc;

	private static int phone = 1;

	String page(MockHttpServletRequestBuilder req) throws Exception {
		MockHttpServletResponse r = mvc.perform(req.with(user(userDetails.loadUserByUsername("admin"))).with(csrf()))
				.andReturn().getResponse();
		assertEquals(200, r.getStatus());
		return HtmlUtils.htmlUnescape(r.getContentAsString(StandardCharsets.UTF_8));
	}

	MockHttpServletRequestBuilder newUser(String login, String phoneContact) {
		return post("/appuser/new").param("login", login).param("phoneContact", phoneContact)
				.param("role", "USER").param("userType", "OTHER").param("userLevel", "REGION_LEVEL")
				.param("password", "Test@2026x").param("repassword", "Test@2026x").param("active", "true");
	}

	static String nextPhone() {
		return String.format("08%08d", phone++);
	}

	@Test
	void creationLesMessagesSontLisibles() throws Exception {
		String html = page(newUser("ab", "123"));
		assertFalse(html.contains("Field error"), "description technique affichée");
		assertFalse(html.contains("userDTO"));
		assertTrue(html.contains("Le formulaire contient des erreurs"), "résumé absent");
		assertTrue(html.contains("Numéro de phone invalide"), "message du téléphone absent");
		// Sous le champ : bloc d'erreur du champ en cause.
		assertTrue(html.contains("invalid-feedback"));
		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM app_user WHERE login = 'ab'", Map.of(),
				Integer.class));
	}

	@Test
	void profilUnTelephoneInvalideRevientAuFormulaire() throws Exception {
		int admin = jdbc.queryForObject("SELECT id FROM app_user WHERE login = 'admin'", Map.of(), Integer.class);
		String html = page(post("/appuser/profile/edit").param("id", String.valueOf(admin)).param("phoneContact", "12")
				.param("lastName", "Admin").param("firstName", "Admin"));
		assertTrue(html.contains("Le formulaire contient des erreurs"));
		assertTrue(html.contains("Numéro de phone invalide"));
		assertFalse(html.contains("Field error"));
		assertFalse(html.contains("Modification effectuée avec succès"));
	}

	static final String RULE = "L'identifiant doit contenir de 5 à 20 caractères, lettres et chiffres uniquement, "
			+ "sans espace, tiret ni caractère spécial.";

	@Test
	void laRegleDeLIdentifiantEstAfficheeAvantSaisie() throws Exception {
		String html = page(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/appuser/new"));
		assertTrue(html.contains(RULE), "aide sous le champ");
		assertFalse(html.contains("Le formulaire contient des erreurs"));
	}

	@Test
	void identifiantAvecTiretBasRefuseAvecLaRegle() throws Exception {
		String html = page(newUser("agent_01", nextPhone()));
		int field = html.indexOf("id=\"inputLogin\"");
		int feedback = html.indexOf("invalid-feedback", field);
		assertTrue(feedback > field && html.substring(feedback, feedback + 300).contains(RULE),
				"message de la règle sous le champ");
		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM app_user WHERE login = 'agent_01'", Map.of(),
				Integer.class));
	}

	@Test
	void identifiantTropCourtOuTropLongRefuse() throws Exception {
		assertTrue(page(newUser("abcd", nextPhone())).contains(RULE));
		assertTrue(page(newUser("a23456789012345678901", nextPhone())).contains(RULE));
	}

	@Test
	void unCompteDeCinqCaracteresPeutModifierSonProfil() throws Exception {
		assertTrue(page(newUser("agent", nextPhone())).contains("Ajout effectué avec succès"));
		int id = jdbc.queryForObject("SELECT id FROM app_user WHERE login = 'agent'", Map.of(), Integer.class);
		String html = page(post("/appuser/profile/edit").param("id", String.valueOf(id)).param("login", "agent")
				.param("phoneContact", nextPhone()).param("lastName", "Agent").param("firstName", "Test"));
		assertFalse(html.contains(RULE), "règle du profil alignée sur 5 caractères");
		assertTrue(html.contains("Modification effectuée avec succès"));
	}
}
