package org.itech.labSampleTracker.dao;

/**
 * Définition unique du TAT (délai de traitement), cahier VI.1 : « médiane du
 * délai entre la collecte et la livraison du résultat ». Toutes les requêtes
 * l'utilisent via ces constantes, pour qu'un même indicateur affiche la même
 * valeur sur tous les écrans et rapports (cahier VI.4).
 *
 * <p>Constantes de compilation : utilisables dans les annotations
 * {@code @Query}. Alias attendus : {@code s} (sample), et {@code ss2}
 * (sample_status) pour {@link #SAMPLE_DAYS}.
 */
public final class TatSql {

	private TatSql() {
	}

	/**
	 * Vrai si aucune date d'étape de l'échantillon ne précède le 1er janvier
	 * 2024, plancher de la saisie. Un échantillon pour lequel c'est faux
	 * (année mal saisie, par exemple 0024) reste compté dans les volumes mais
	 * sort de toutes les durées : TAT, durées par étape, délai au laboratoire,
	 * délai d'acheminement, durées de l'export. LEAST ignore les dates vides ;
	 * la date de collecte est toujours renseignée.
	 */
	public static final String DATES_FROM_2024 = "(LEAST(s.collection_date, s.pickup_date, "
			+ "s.deliver_at_hub_date, s.accepted_at_hub_date, s.deliver_at_lab_date, s.accepted_at_lab_date, "
			+ "s.analysis_completed_date, s.analysis_released_date, s.result_reported_date, "
			+ "s.result_collection_date, s.result_delivery_date, s.rejection_date) >= TIMESTAMP '2024-01-01')";

	/**
	 * TAT d'un échantillon livré, en jours décimaux : livraison du résultat −
	 * collecte. NULL si le résultat n'est pas livré ou si une date d'étape
	 * précède 2024 (ignoré par PERCENTILE_CONT).
	 */
	public static final String DAYS = "CASE WHEN " + DATES_FROM_2024
			+ " THEN EXTRACT(EPOCH FROM (s.result_delivery_date - s.collection_date)) / 86400.0 END";

	/** Médiane du TAT sur les échantillons livrés, 0 s'il n'y en a aucun. */
	public static final String MEDIAN = "COALESCE(PERCENTILE_CONT(0.5) WITHIN GROUP (ORDER BY " + DAYS
			+ "), 0)::numeric(10,1)";

	/**
	 * TAT individuel affiché dans la liste des échantillons, en jours entiers,
	 * depuis la collecte :
	 * <ul>
	 * <li>dossier terminé : jusqu'à la date de son étape finale (remise du
	 * résultat, rejet, fin d'analyse pour une analyse échouée) ; NULL si cette
	 * date n'est pas renseignée, la liste affiche alors « - » ;</li>
	 * <li>dossier en cours : jusqu'à maintenant ;</li>
	 * <li>dans tous les cas, NULL si une date d'étape précède 2024
	 * ({@link #DATES_FROM_2024}).</li>
	 * </ul>
	 * Pour un dossier livré, la valeur est celle de {@link #DAYS}, arrondie au
	 * jour inférieur.
	 */
	public static final String SAMPLE_DAYS = "CASE WHEN " + DATES_FROM_2024 + " THEN "
			+ "CAST(FLOOR(EXTRACT(EPOCH FROM ("
			+ "    CASE ss2.status "
			+ "      WHEN 'RESULT_ON_SITE' THEN CAST(s.result_delivery_date AS TIMESTAMP) "
			+ "      WHEN 'NON_CONFORM' THEN CAST(s.rejection_date AS TIMESTAMP) "
			+ "      WHEN 'ANALYSIS_FAILED' THEN CAST(s.analysis_completed_date AS TIMESTAMP) "
			+ "      ELSE LOCALTIMESTAMP END"
			+ "    - CAST(s.collection_date AS TIMESTAMP))) / 86400) AS INT) END";
}
