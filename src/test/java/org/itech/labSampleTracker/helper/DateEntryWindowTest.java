package org.itech.labSampleTracker.helper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** Fenêtre de saisie des dates : stricte sur le web, refus des seules dates impossibles à la synchronisation. */
class DateEntryWindowTest {

	private static final ZoneId ZONE = ZoneId.of("Africa/Abidjan");
	private static final Instant NOW = LocalDateTime.of(2026, 12, 1, 10, 0).atZone(ZONE).toInstant();

	private static Date at(LocalDateTime t) {
		return Date.from(t.atZone(ZONE).toInstant());
	}

	private static Date in(Duration d) {
		return Date.from(NOW.plus(d));
	}

	@Test
	void webLaFenetreCommenceAuDebutDuJourJMoinsN() {
		assertTrue(DateEntryWindow.webError("collecte", at(LocalDateTime.of(2026, 11, 1, 0, 0)), NOW, 30, ZONE)
				.isEmpty(), "J-30 à 0 h");
		assertEquals("La date de collecte (31/10/2026) est antérieure à la fenêtre de saisie de 30 jours : "
				+ "au plus tôt le 01/11/2026.",
				DateEntryWindow.webError("collecte", at(LocalDateTime.of(2026, 10, 31, 23, 59)), NOW, 30, ZONE)
						.orElseThrow());
	}

	@Test
	void webAucuneDateDansLeFutur() {
		assertTrue(DateEntryWindow.webError("dépôt au labo", in(Duration.ofMinutes(4)), NOW, 30, ZONE).isEmpty(),
				"tolérance de 5 minutes");
		assertEquals("La date de dépôt au labo (01/12/2026) est dans le futur.",
				DateEntryWindow.webError("dépôt au labo", in(Duration.ofMinutes(10)), NOW, 30, ZONE).orElseThrow());
	}

	@Test
	void webFenetreNulleAujourdhuiSeulement() {
		assertTrue(DateEntryWindow.webError("collecte", at(LocalDateTime.of(2026, 12, 1, 0, 5)), NOW, 0, ZONE)
				.isEmpty());
		assertTrue(DateEntryWindow.webError("collecte", at(LocalDateTime.of(2026, 11, 30, 23, 0)), NOW, 0, ZONE)
				.isPresent());
	}

	@Test
	void synchronisationSeulesLesDatesImpossiblesSontRefusees() {
		assertTrue(DateEntryWindow.syncError("collecte", at(LocalDateTime.of(2026, 6, 1, 8, 0)), NOW).isEmpty(),
				"ancienne mais possible");
		assertTrue(DateEntryWindow.syncError("collecte", in(Duration.ofHours(23)), NOW).isEmpty(),
				"tolérance de 24 heures");
		assertTrue(DateEntryWindow.syncError("collecte", in(Duration.ofHours(25)), NOW).orElseThrow()
				.endsWith("est dans le futur."));
		assertTrue(DateEntryWindow.syncError("collecte", at(LocalDateTime.of(2023, 12, 31, 12, 0)), NOW).orElseThrow()
				.endsWith("est antérieure au 1er janvier 2024."));
	}

	@Test
	void seulesLesDatesSaisiesOuModifieesSontControlees() {
		Date old = at(LocalDateTime.of(2025, 1, 10, 9, 0));
		Date now = Date.from(NOW);
		Map<String, Date> before = new LinkedHashMap<>();
		before.put("collecte", old);
		before.put("fin d'analyse", null);
		Map<String, Date> after = new LinkedHashMap<>();
		after.put("collecte", new Date(old.getTime() + 300)); // même seconde
		after.put("fin d'analyse", now);
		assertEquals(Map.of("fin d'analyse", now), DateEntryWindow.changed(before, after));
		assertEquals(2, DateEntryWindow.changed(null, after).size(), "échantillon nouveau : toutes ses dates");
	}

	@Test
	void laDatePrelevementEchappeALaFenetreMaisPasAuxDatesImpossibles() {
		Date veryOld = at(LocalDateTime.of(2024, 3, 1, 8, 0));
		assertTrue(DateEntryWindow.webError(DateEntryWindow.SAMPLING, veryOld, NOW, 30, ZONE).isEmpty());
		assertTrue(DateEntryWindow.webError(DateEntryWindow.SAMPLING, at(LocalDateTime.of(2023, 12, 1, 8, 0)), NOW, 30,
				ZONE).orElseThrow().endsWith("est antérieure au 1er janvier 2024."));
		assertTrue(DateEntryWindow.webError(DateEntryWindow.SAMPLING, in(Duration.ofHours(1)), NOW, 30, ZONE)
				.orElseThrow().endsWith("est dans le futur."));
	}

	@Test
	void laDatePrelevementNeSuitPasLaDateDeCollecte() {
		Date collected = at(LocalDateTime.of(2026, 11, 20, 9, 0));
		Map<String, Date> sampling = Map.of(DateEntryWindow.SAMPLING, at(LocalDateTime.of(2026, 11, 20, 10, 0)));
		assertEquals("La date de prélèvement (20/11/2026 10:00) est postérieure à la date de collecte (20/11/2026 09:00).",
				DateEntryWindow.samplingAfterCollection(sampling, sampling.get(DateEntryWindow.SAMPLING), collected, ZONE)
						.orElseThrow());
		assertTrue(DateEntryWindow.samplingAfterCollection(sampling, collected, collected, ZONE).isEmpty(), "égale");
		// Collecte modifiée seule : le prélèvement enregistré est comparé.
		Map<String, Date> collection = Map.of(DateEntryWindow.COLLECTION, collected);
		assertTrue(DateEntryWindow.samplingAfterCollection(collection, at(LocalDateTime.of(2026, 11, 21, 8, 0)),
				collected, ZONE).isPresent());
		assertTrue(DateEntryWindow.samplingAfterCollection(Map.of(), at(LocalDateTime.of(2026, 11, 21, 8, 0)),
				collected, ZONE).isEmpty(), "rien de saisi");
	}
}
