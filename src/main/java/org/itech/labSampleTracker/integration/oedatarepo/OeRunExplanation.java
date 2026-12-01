package org.itech.labSampleTracker.integration.oedatarepo;

import java.util.ArrayList;
import java.util.List;

/**
 * Résultat d'un lancement de la synchronisation OpenELIS, en clair : ce qui a
 * été examiné et mis à jour, pourquoi un échantillon examiné n'a pas été mis à
 * jour, et ce qui n'a pas été examiné.
 */
public final class OeRunExplanation {

	private OeRunExplanation() {
	}

	/**
	 * @param exhausted         échantillons dont le numéro labo est resté
	 *                          introuvable après {@code maxAttempts} essais
	 * @param withoutLabNumber  échantillons reçus au laboratoire sans numéro labo
	 */
	public static String explain(OeAnalysisBatchService.RunSummary s, long exhausted, long withoutLabNumber,
			int maxAttempts) {
		StringBuilder out = new StringBuilder("Terminé : ")
				.append(count(s.getExamined(), "examiné", "examinés")).append(", ")
				.append(count(s.getUpdated(), "mis à jour", "mis à jour")).append(", ")
				.append(count(s.getErrors(), "erreur", "erreurs")).append('.');

		List<String> why = new ArrayList<>();
		if (s.getNotFound() > 0) {
			why.add(count(s.getNotFound(), "numéro labo inconnu", "numéros labo inconnus")
					+ " d'OpenELIS (échantillon non saisi dans OpenELIS, ou sous un autre numéro)");
		}
		if (s.getPending() > 0) {
			why.add(count(s.getPending(), "analyse encore en cours", "analyses encore en cours")
					+ " dans OpenELIS, sans date à reporter pour l'instant");
		}
		if (s.getErrors() > 0) {
			why.add(count(s.getErrors(), "erreur", "erreurs")
					+ " de communication avec OpenELIS, nouvel essai au prochain passage");
		}
		if (!why.isEmpty() && s.getUpdated() < s.getExamined()) {
			out.append(" Non mis à jour : ").append(String.join(" ; ", why)).append('.');
		}

		List<String> skipped = new ArrayList<>();
		if (exhausted > 0) {
			skipped.add(count(exhausted, "échantillon", "échantillons") + " dont le numéro labo est resté introuvable après "
					+ maxAttempts + " essais (remise à zéro possible ligne par ligne)");
		}
		if (withoutLabNumber > 0) {
			skipped.add(count(withoutLabNumber, "échantillon reçu", "échantillons reçus")
					+ " au laboratoire sans numéro labo (voir le tableau par laboratoire)");
		}
		if (!skipped.isEmpty()) {
			out.append(" Non examinés : ").append(String.join(" ; ", skipped)).append('.');
		}
		if (s.getExamined() == 0 && skipped.isEmpty()) {
			out.append(" Aucun échantillon à examiner : il n'y a pas d'échantillon en attente de résultat avec un numéro labo.");
		}
		return out.toString();
	}

	private static String count(long n, String singular, String plural) {
		return n + " " + (n > 1 ? plural : singular);
	}
}
