package org.itech.labSampleTracker.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.itech.labSampleTracker.service_impl.UserDetailsServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Manuels de procédure, de bout en bout (sécurité, contrôleurs, vues,
 * PostgreSQL) : publication par un administrateur national, consultation par
 * tout utilisateur connecté, manuel inactif masqué, écriture refusée aux
 * autres profils, reprise du manuel de procédure déjà publié.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
		"app.jwt.secret=bHN0cmFja2VyLWludGVncmF0aW9uLXRlc3RzLW9ubHktc2VjcmV0LWtleS1ub3QtZm9yLXByb2R1Y3Rpb24tdXNlLTAwMDE=",
		"spring.liquibase.default-schema=sample_tracker",
		"management.server.port=-1",
		"logging.file.name=",
		"lstracker.oedatarepo.enabled=false" })
@AutoConfigureMockMvc
class ProcedureDocumentIntegrationTest {

	@Container
	static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:14")
			.withInitScript("testcontainers/create-schema.sql");

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", () -> PG.getJdbcUrl() + "&currentSchema=sample_tracker");
		registry.add("spring.datasource.username", PG::getUsername);
		registry.add("spring.datasource.password", PG::getPassword);
	}

	private static final byte[] PDF = "%PDF-1.4 manuel de test".getBytes(StandardCharsets.US_ASCII);

	@Autowired
	private MockMvc mvc;
	@Autowired
	private NamedParameterJdbcTemplate jdbc;
	@Autowired
	private UserDetailsServiceImpl userDetails;

	private static boolean ready;

	@BeforeEach
	void consultationAccount() {
		if (!ready) {
			// Compte de consultation, mot de passe à jour (sinon redirigé vers son changement).
			jdbc.update("INSERT INTO app_user (login, password, phone_contact, role, user_level, password_reset, "
					+ "password_expire_at) VALUES ('lecteur', 'x', '0700000099', 'USER', 'CENTRAL_LEVEL', FALSE, "
					+ "now() + interval '1 year')", Map.of());
			ready = true;
		}
	}

	private RequestPostProcessor as(String login) {
		return user(userDetails.loadUserByUsername(login));
	}

	private MockMultipartHttpServletRequestBuilder publish(String title, boolean active) {
		MockMultipartHttpServletRequestBuilder req = multipart("/manuels/procedures")
				.file(new MockMultipartFile("file", "procedure.pdf", "application/pdf", PDF));
		req.param("title", title).param("description", "Description de " + title).param("displayOrder", "2");
		if (active) {
			req.param("active", "true");
		}
		return req;
	}

	private int idOf(String title) {
		return jdbc.queryForObject("SELECT id FROM procedure_document WHERE title = :t", Map.of("t", title),
				Integer.class);
	}

	@Test
	void lAdministrateurPublieEtToutUtilisateurConsulte() throws Exception {
		mvc.perform(publish("Collecte au site", true).with(as("admin")).with(csrf()))
				.andExpect(status().is3xxRedirection());
		String list = mvc.perform(get("/aide/procedures").with(as("lecteur"))).andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		assertTrue(list.contains("Collecte au site"), list);
		byte[] pdf = mvc.perform(get("/aide/procedures/" + idOf("Collecte au site")).with(as("lecteur")))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
		assertEquals(new String(PDF, StandardCharsets.US_ASCII), new String(pdf, StandardCharsets.US_ASCII));
	}

	@Test
	void unManuelInactifNEstProposeQuALAdministration() throws Exception {
		mvc.perform(publish("Brouillon interne", false).with(as("admin")).with(csrf()))
				.andExpect(status().is3xxRedirection());
		int id = idOf("Brouillon interne");
		String list = mvc.perform(get("/aide/procedures").with(as("lecteur"))).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8);
		assertFalse(list.contains("Brouillon interne"));
		mvc.perform(get("/aide/procedures/" + id).with(as("lecteur"))).andExpect(status().isNotFound());
		mvc.perform(get("/manuels/procedures/" + id + "/fichier").with(as("admin"))).andExpect(status().isOk());
		String admin = mvc.perform(get("/manuels").with(as("admin"))).andExpect(status().isOk()).andReturn()
				.getResponse().getContentAsString(StandardCharsets.UTF_8);
		assertTrue(admin.contains("Brouillon interne"));
	}

	@Test
	void lEcritureEstReserveeAuxAdministrateursNationaux() throws Exception {
		mvc.perform(publish("Tentative", true).with(as("lecteur")).with(csrf())).andExpect(status().isForbidden());
		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM procedure_document WHERE title = 'Tentative'",
				Map.of(), Integer.class));
		mvc.perform(get("/manuels/procedures/1/fichier").with(as("lecteur"))).andExpect(status().isForbidden());
	}

	@Test
	void lAncienneAdresseRenvoieVersLaListe() throws Exception {
		mvc.perform(get("/aide/manuel-procedure").with(as("lecteur"))).andExpect(redirectedUrl("/aide/procedures"));
	}

	@Test
	void leManuelDeProcedureDejaPublieEstRepris() throws Exception {
		jdbc.update("INSERT INTO help_document (code, file_name, content_type, content, size_bytes, uploaded_at, "
				+ "uploaded_by) VALUES ('PROCEDURE_MANUAL', 'ancien.pdf', 'application/pdf', :c, :n, now(), 'admin')",
				Map.of("c", PDF, "n", PDF.length));
		// SQL du changeset de reprise, tel que Liquibase l'exécute sur une base existante.
		String xml = Files.readString(Path.of("src/main/resources/db/changelog/changes/2.x/add_procedure_document_table.xml"));
		Matcher m = Pattern.compile("id=\"move-procedure-manual-to-procedure-document\".*?<sql>(.*?)</sql>",
				Pattern.DOTALL).matcher(xml);
		assertTrue(m.find());
		for (String statement : m.group(1).split(";")) {
			if (!statement.isBlank()) {
				jdbc.update(statement, Map.of());
			}
		}
		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM help_document WHERE code = 'PROCEDURE_MANUAL'",
				Map.of(), Integer.class));
		assertEquals("ancien.pdf", jdbc.queryForObject(
				"SELECT file_name FROM procedure_document WHERE title = 'Manuel de procédure'", Map.of(), String.class));
	}
}
