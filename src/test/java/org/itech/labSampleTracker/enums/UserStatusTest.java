package org.itech.labSampleTracker.enums;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.text.SimpleDateFormat;
import java.util.Date;

import org.junit.jupiter.api.Test;

/** Statut unique d'un compte, par priorité, et ses infobulles. */
class UserStatusTest {

	@Test
	void prioriteDesactiveVerrouilleMotDePasseActif() {
		assertEquals(UserStatus.DISABLED, UserStatus.of(false, true, true));
		assertEquals(UserStatus.DISABLED, UserStatus.of(null, false, false));
		assertEquals(UserStatus.LOCKED, UserStatus.of(true, true, true));
		assertEquals(UserStatus.PASSWORD_RESET, UserStatus.of(true, false, true));
		assertEquals(UserStatus.ACTIVE, UserStatus.of(true, false, false));
		assertEquals(UserStatus.ACTIVE, UserStatus.of(true, null, null));
	}

	@Test
	void libellesEtCouleurs() {
		assertEquals("Désactivé", UserStatus.DISABLED.getLabel());
		assertEquals("Verrouillé", UserStatus.LOCKED.getLabel());
		assertEquals("Mot de passe à changer", UserStatus.PASSWORD_RESET.getLabel());
		assertEquals("Actif", UserStatus.ACTIVE.getLabel());
		assertEquals("st-reset", UserStatus.PASSWORD_RESET.getCssClass());
	}

	@Test
	void infobulleDuVerrouillage() {
		Date when = new Date(1_796_000_000_000L);
		String day = new SimpleDateFormat("dd/MM/yyyy 'à' HH:mm").format(when);
		assertEquals("Bloqué après 5 échecs de connexion consécutifs, le " + day + ". Le cadenas le déverrouille.",
				UserStatus.LOCKED.tooltip(UserStatus.LOCKED_BY_LOGIN_ATTEMPTS, when));
		assertEquals("Verrouillé par un administrateur, le " + day + ". Le cadenas le déverrouille.",
				UserStatus.LOCKED.tooltip(UserStatus.LOCKED_BY_ADMIN, when));
		assertTrue(UserStatus.LOCKED.tooltip(null, null).contains("date non enregistrée"));
	}

	@Test
	void codeDeFiltre() {
		assertEquals(UserStatus.LOCKED, UserStatus.fromCode("locked"));
		assertNull(UserStatus.fromCode(""));
		assertNull(UserStatus.fromCode("INCONNU"));
	}
}
