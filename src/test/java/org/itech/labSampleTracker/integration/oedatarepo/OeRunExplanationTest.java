package org.itech.labSampleTracker.integration.oedatarepo;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Résultat d'un lancement de la synchronisation OpenELIS, expliqué en clair. */
class OeRunExplanationTest {

	private static OeAnalysisBatchService.RunSummary run(int examined, int updated, int errors, int pending,
			int notFound) {
		return new OeAnalysisBatchService.RunSummary(false, examined, updated, errors, pending, notFound);
	}

	@Test
	void deuxExaminesAucunMisAJourNumerosInconnus() {
		assertEquals("Terminé : 2 examinés, 0 mis à jour, 0 erreur. Non mis à jour : 2 numéros labo inconnus "
				+ "d'OpenELIS (échantillon non saisi dans OpenELIS, ou sous un autre numéro). Non examinés : "
				+ "4446 échantillons dont le numéro labo est resté introuvable après 5 essais (remise à zéro "
				+ "possible ligne par ligne) ; 310 échantillons reçus au laboratoire sans numéro labo (voir le "
				+ "tableau par laboratoire).", OeRunExplanation.explain(run(2, 0, 0, 0, 2), 4446, 310, 5));
	}

	@Test
	void analysesEnCoursEtErreur() {
		assertEquals("Terminé : 3 examinés, 1 mis à jour, 1 erreur. Non mis à jour : 1 analyse encore en cours "
				+ "dans OpenELIS, sans date à reporter pour l'instant ; 1 erreur de communication avec OpenELIS, "
				+ "nouvel essai au prochain passage.", OeRunExplanation.explain(run(3, 1, 1, 1, 0), 0, 0, 5));
	}

	@Test
	void rienAExaminer() {
		assertEquals("Terminé : 0 examiné, 0 mis à jour, 0 erreur. Aucun échantillon à examiner : il n'y a pas "
				+ "d'échantillon en attente de résultat avec un numéro labo.",
				OeRunExplanation.explain(run(0, 0, 0, 0, 0), 0, 0, 5));
	}

	@Test
	void toutMisAJour() {
		assertEquals("Terminé : 4 examinés, 4 mis à jour, 0 erreur.",
				OeRunExplanation.explain(run(4, 4, 0, 0, 0), 0, 0, 5));
	}
}
