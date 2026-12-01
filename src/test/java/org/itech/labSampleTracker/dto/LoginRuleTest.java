package org.itech.labSampleTracker.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;

/** Règle de l'identifiant, identique à la création (UserDTO) et au profil (ProfileDTO). */
class LoginRuleTest {

	private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

	private static Set<String> userErrors(String login) {
		UserDTO dto = new UserDTO();
		dto.setLogin(login);
		return VALIDATOR.validateProperty(dto, "login").stream().map(ConstraintViolation::getMessage)
				.collect(Collectors.toSet());
	}

	private static Set<String> profileErrors(String login) {
		ProfileDTO dto = new ProfileDTO();
		dto.setLogin(login);
		return VALIDATOR.validateProperty(dto, "login").stream().map(ConstraintViolation::getMessage)
				.collect(Collectors.toSet());
	}

	@ParameterizedTest
	@ValueSource(strings = { "agent_01", "agent-01", "agent 01", "agént01", "abcd", "a23456789012345678901" })
	void identifiantsRefusesAvecLeMessageDeLaRegle(String login) {
		assertEquals(Set.of(LoginRule.MESSAGE), userErrors(login), "création : " + login);
		assertEquals(Set.of(LoginRule.MESSAGE), profileErrors(login), "profil : " + login);
	}

	@ParameterizedTest
	@ValueSource(strings = { "agent", "Agent01", "a2345678901234567890" })
	void identifiantsValides(String login) {
		assertTrue(userErrors(login).isEmpty(), "création : " + login);
		assertTrue(profileErrors(login).isEmpty(), "profil : " + login + " (5 caractères admis)");
	}

	@Test
	void leMessageDitToutLaRegle() {
		assertEquals("L'identifiant doit contenir de 5 à 20 caractères, lettres et chiffres uniquement, "
				+ "sans espace, tiret ni caractère spécial.", LoginRule.MESSAGE);
		for (String login : List.of("abcde", "abcdefghijklmnopqrst")) {
			assertTrue(login.matches(LoginRule.PATTERN), login);
		}
	}
}
