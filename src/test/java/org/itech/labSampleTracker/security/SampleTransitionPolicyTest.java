package org.itech.labSampleTracker.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Date;
import java.util.EnumSet;
import java.util.Set;

import org.itech.labSampleTracker.entities.AppUser;
import org.itech.labSampleTracker.security.SampleTransitionPolicy.Before;
import org.itech.labSampleTracker.security.SampleTransitionPolicy.Profile;
import org.itech.labSampleTracker.security.SampleTransitionPolicy.Requested;
import org.itech.labSampleTracker.security.SampleTransitionPolicy.Step;
import org.junit.jupiter.api.Test;

/** Étapes d'un échantillon permises selon le profil. */
class SampleTransitionPolicyTest {

	private static AppUser user(String role, String type) {
		AppUser u = new AppUser();
		u.setRole(role);
		u.setUserType(type);
		return u;
	}

	@Test
	void leProfilVientDuRoleOuDuType() {
		assertEquals(Profile.CONVEYOR, SampleTransitionPolicy.profileOf(user("USER", "CONVOYEUR")));
		assertEquals(Profile.CONVEYOR, SampleTransitionPolicy.profileOf(user("CONVOYEUR", "AUTRE")));
		assertEquals(Profile.LABORATORY, SampleTransitionPolicy.profileOf(user("BIOLOGISTE", "BIOLOGISTE")));
		assertEquals(Profile.LABORATORY, SampleTransitionPolicy.profileOf(user("USER", "BIOLOGISTE")));
		assertEquals(Profile.CONVEYOR_AND_LABORATORY, SampleTransitionPolicy.profileOf(user("BIOLOGISTE", "CONVOYEUR")));
		assertEquals(Profile.ADMIN, SampleTransitionPolicy.profileOf(user("ADMIN", "AUTRE")));
		assertEquals(Profile.ADMIN, SampleTransitionPolicy.profileOf(user("SUPER_ADMIN", null)));
		assertEquals(Profile.CONSULTATION, SampleTransitionPolicy.profileOf(user("USER", "AUTRE")));
		assertEquals(Profile.CONSULTATION, SampleTransitionPolicy.profileOf(user("USER", null)));
		assertEquals(Profile.CONSULTATION, SampleTransitionPolicy.profileOf(user("USER", "")));
		assertEquals(Profile.CONSULTATION, SampleTransitionPolicy.profileOf(user("SUPERVISEUR_REGION", "ADMIN")));
		assertEquals(Profile.CONSULTATION, SampleTransitionPolicy.profileOf(user("MANAGER", "CONVOYEUR")));
		assertEquals(Profile.CONSULTATION, SampleTransitionPolicy.profileOf(null));
	}

	@Test
	void matriceDesEtapesParProfil() {
		for (Step step : Step.values()) {
			assertTrue(allowed(Profile.ADMIN, step), "admin " + step);
			assertTrue(allowed(Profile.CONVEYOR_AND_LABORATORY, step), "convoyeur et labo " + step);
			assertEquals(!step.isLaboratory(), allowed(Profile.CONVEYOR, step), "convoyeur " + step);
			assertFalse(allowed(Profile.CONSULTATION, step), "consultation " + step);
			assertEquals(step.isLaboratory(), allowed(Profile.LABORATORY, step), "labo " + step);
		}
		assertEquals(Set.of(Step.ACCEPTANCE, Step.REJECTION, Step.ANALYSIS_DONE, Step.ANALYSIS_FAILED, Step.RESULT_READY,
				Step.TRANSFER),
				EnumSet.copyOf(java.util.Arrays.stream(Step.values()).filter(Step::isLaboratory).toList()));
	}

	private static boolean allowed(Profile p, Step s) {
		return SampleTransitionPolicy.refusal(p, null, EnumSet.of(s)).isEmpty();
	}

	@Test
	void lesStatutsPortentLeurEtape() {
		assertEquals(Step.COLLECTION, Step.ofStatus("ON_TRANSIT"));
		assertEquals(Step.DEPOSIT, Step.ofStatus("RECEIVED_AT_DISTRICT_LAB"));
		assertEquals(Step.ACCEPTANCE, Step.ofStatus("ACCEPTED_AT_HUB"));
		assertEquals(Step.REJECTION, Step.ofStatus("NON_CONFORM"));
		assertEquals(Step.ANALYSIS_DONE, Step.ofStatus("ANALYSIS_DONE"));
		assertEquals(Step.ANALYSIS_FAILED, Step.ofStatus("ANALYSIS_FAILED"));
		assertEquals(Step.RESULT_COLLECTION, Step.ofStatus("RESULT_COLLECTED"));
		assertEquals(Step.RESULT_DELIVERY, Step.ofStatus("RESULT_ON_SITE"));
	}

	private static final Date T0 = new Date(1_790_000_000_000L);
	private static final Date T1 = new Date(1_790_000_600_000L);

	private static Before accepted() {
		return new Before("ACCEPTED_AT_DISTRICT_LAB", T0, "LN-1", null, null, null, null, null, T0, null, 7L, T0, 3L,
				null, null);
	}

	private static Requested same(Before b) {
		return new Requested(b.status(), b.accepted(), b.labNumber(), b.analysisCompleted(), b.analysisReleased(),
				b.rejectionType(), b.rejectionComment(), b.rejectionDate(), b.collection(), b.pickup(), b.fromSite(),
				b.delivered(), b.deliveredLab(), b.resultCollection(), b.resultDelivery());
	}

	@Test
	void unRenvoiSansChangementNEstPasUneEtape() {
		assertTrue(SampleTransitionPolicy.stepsOf(accepted(), same(accepted())).isEmpty());
		// Même date à la milliseconde près (aller-retour par le mobile).
		Requested r = new Requested("ACCEPTED_AT_DISTRICT_LAB", new Date(T0.getTime() + 400), "LN-1", null, null, null,
				null, null, T0, null, 7L, T0, 3L, null, null);
		assertTrue(SampleTransitionPolicy.stepsOf(accepted(), r).isEmpty());
	}

	@Test
	void uneValeurVideNEstPasUneEtapeEtLaValeurDuServeurEstGardee() {
		Requested stale = new Requested("ACCEPTED_AT_DISTRICT_LAB", null, null, null, null, null, null, null, T0, null,
				7L, T0, 3L, null, null);
		assertTrue(SampleTransitionPolicy.stepsOf(accepted(), stale).isEmpty());
		assertTrue(SampleTransitionPolicy.keepsServerValue(Profile.CONVEYOR, true, null, T0));
		assertFalse(SampleTransitionPolicy.keepsServerValue(Profile.LABORATORY, true, null, T0), "le labo peut effacer");
		assertFalse(SampleTransitionPolicy.keepsServerValue(Profile.CONVEYOR, true, T1, T0), "valeur renseignée");
	}

	@Test
	void unNouvelEchantillonEstUneCollecte() {
		Requested r = new Requested("ON_TRANSIT", null, null, null, null, null, null, null, T0, null, 7L, null, null,
				null, null);
		assertEquals(EnumSet.of(Step.COLLECTION), SampleTransitionPolicy.stepsOf(null, r));
		assertTrue(SampleTransitionPolicy.refusal(Profile.LABORATORY, null, SampleTransitionPolicy.stepsOf(null, r))
				.isPresent());
	}

	@Test
	void leDepotNeSeModifiePlusApresReception() {
		Requested r = new Requested("ACCEPTED_AT_DISTRICT_LAB", T0, "LN-1", null, null, null, null, null, T0, null, 7L,
				T1, 3L, null, null);
		Set<Step> steps = SampleTransitionPolicy.stepsOf(accepted(), r);
		assertEquals(EnumSet.of(Step.DEPOSIT), steps);
		assertTrue(SampleTransitionPolicy.refusal(Profile.CONVEYOR, accepted(), steps).orElseThrow()
				.contains("réceptionné"));
		assertTrue(SampleTransitionPolicy.refusal(Profile.ADMIN, accepted(), steps).isEmpty());
	}

	@Test
	void leMessageNommeLEtapeEtLeProfil() {
		String m = SampleTransitionPolicy.refusal(Profile.CONVEYOR, null, EnumSet.of(Step.ACCEPTANCE)).orElseThrow();
		assertEquals("Étape réservée au laboratoire (acceptation) : refusée pour un compte convoyeur.", m);
		String l = SampleTransitionPolicy.refusal(Profile.LABORATORY, null, EnumSet.of(Step.RESULT_DELIVERY))
				.orElseThrow();
		assertEquals("Étape réservée au convoyeur (remise des résultats) : refusée pour un compte de laboratoire.", l);
	}

	@Test
	void leRangDesStatutsSuitLeParcours() {
		String[] parcours = { "ON_TRANSIT", "RECEIVED_AT_HUB", "ACCEPTED_AT_HUB", "RECEIVED_AT_DISTRICT_LAB",
				"ACCEPTED_AT_DISTRICT_LAB", "ANALYSIS_DONE", "RESULT_COLLECTED", "RESULT_ON_SITE" };
		for (int i = 1; i < parcours.length; i++) {
			assertTrue(SampleTransitionPolicy.goesBack(parcours[i], parcours[i - 1]), parcours[i - 1]);
			assertFalse(SampleTransitionPolicy.goesBack(parcours[i - 1], parcours[i]), parcours[i]);
		}
		assertTrue(SampleTransitionPolicy.goesBack("ACCEPTED_AT_DISTRICT_LAB", "RECEIVED_AT_DISTRICT_LAB"));
		assertTrue(SampleTransitionPolicy.goesBack("RESULT_ON_SITE", "RESULT_COLLECTED"));
		assertFalse(SampleTransitionPolicy.goesBack("ACCEPTED_AT_DISTRICT_LAB", "ACCEPTED_AT_DISTRICT_LAB"));
		assertFalse(SampleTransitionPolicy.goesBack("NON_CONFORM", "ANALYSIS_FAILED"), "même rang");
		assertFalse(SampleTransitionPolicy.goesBack(null, "ON_TRANSIT"));
		assertFalse(SampleTransitionPolicy.goesBack("ACCEPTED_AT_HUB", "INCONNU"));
	}

	@Test
	void leTransfertEstReserveAuLaboratoireEtAuxAdministrateurs() {
		assertTrue(allowed(Profile.LABORATORY, Step.TRANSFER));
		assertTrue(allowed(Profile.ADMIN, Step.TRANSFER));
		assertEquals("Étape réservée au laboratoire (transfert vers un autre laboratoire) : refusée pour un compte convoyeur.",
				SampleTransitionPolicy.refusal(Profile.CONVEYOR, null, EnumSet.of(Step.TRANSFER)).orElseThrow());
		assertFalse(allowed(Profile.CONSULTATION, Step.TRANSFER));
	}

	@Test
	void receptionParLeLaboratoire() {
		assertTrue(SampleTransitionPolicy.receivedAtLab("ACCEPTED_AT_DISTRICT_LAB", null));
		assertTrue(SampleTransitionPolicy.receivedAtLab("RESULT_ON_SITE", null));
		assertTrue(SampleTransitionPolicy.receivedAtLab("RECEIVED_AT_DISTRICT_LAB", T0), "date d'acceptation");
		assertFalse(SampleTransitionPolicy.receivedAtLab("ACCEPTED_AT_HUB", null), "labo relais : dépôt au labo à suivre");
		assertFalse(SampleTransitionPolicy.receivedAtLab("RECEIVED_AT_DISTRICT_LAB", null));
		assertFalse(SampleTransitionPolicy.receivedAtLab(null, null));
	}
}
