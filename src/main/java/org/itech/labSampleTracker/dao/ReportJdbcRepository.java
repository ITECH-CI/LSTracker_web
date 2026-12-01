package org.itech.labSampleTracker.dao;

import java.util.List;
import java.util.Map;

import org.itech.labSampleTracker.dto.DashboardFilter;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ReportJdbcRepository {
	private final NamedParameterJdbcTemplate jdbc;

	public ReportJdbcRepository(NamedParameterJdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	private static final String SCOPE_JOIN = " LEFT JOIN sample_retrieving sr ON sr.id = s.sample_retrieving_id "
			+ " LEFT JOIN site st ON st.id = COALESCE(sr.site_id, s.requester_site_id) LEFT JOIN district dis ON dis.id = st.district_id ";

	private static final String SCOPE_WHERE = " AND (CAST(:siteId AS INT) IS NULL OR st.id = CAST(:siteId AS INT)) "
			+ " AND (CAST(:districtId AS INT) IS NULL OR dis.id = CAST(:districtId AS INT)) "
			+ " AND (CAST(:regionId AS INT) IS NULL OR dis.region_id = CAST(:regionId AS INT)) "
			+ " AND (CAST(:labId AS INT) IS NULL OR s.destination_lab_id = CAST(:labId AS INT)) "
			+ " AND (CAST(:riderId AS INT) IS NULL OR sr.app_user_id = CAST(:riderId AS INT)) "
			+ " AND (:accessibleSiteIdsActive = FALSE OR st.id IN (:accessibleSiteIds)) "
			+ DashboardFilter.SAMPLE_FILTER_SQL;

	// --------- 0) Kilométrage par mois ----------
	//
	// Même règle que la distance totale du tableau de bord
	// (DashboardAdvancedRepository.coverage) : échantillons collectés sur la
	// période, trajets de collecte et de remise des résultats, trajet
	// exploitable selon validLeg, trajet partagé par plusieurs échantillons
	// (mêmes relevés) compté une fois. Chaque trajet distinct est rattaché au
	// premier mois de collecte de ses échantillons : la somme des mois égale
	// la distance totale du tableau de bord pour les mêmes filtres.
	public List<Map<String, Object>> mileageByMonth(DashboardFilter f, Integer riderId) {
		String sql = "WITH scope_samples AS ( "
				+ "  SELECT s.collection_date, s.collection_start_mileage, s.collection_end_mileage, "
				+ "         s.result_start_mileage, s.result_end_mileage, sr.app_user_id AS conveyor_id "
				+ "  FROM sample s " + SCOPE_JOIN
				+ "  WHERE (CAST(:startDate AS DATE) IS NULL OR s.collection_date >= CAST(:startDate AS DATE)) "
				+ "  AND (CAST(:endDate AS DATE) IS NULL OR s.collection_date < CAST(:endDate AS DATE) + 1) "
				+ SCOPE_WHERE
				+ "), legs AS ( "
				+ "  SELECT 'C' AS leg, conveyor_id, collection_start_mileage AS st, collection_end_mileage AS en, collection_date "
				+ "  FROM scope_samples WHERE collection_end_mileage IS NOT NULL "
				+ "  UNION ALL "
				+ "  SELECT 'R', NULL, result_start_mileage, result_end_mileage, collection_date "
				+ "  FROM scope_samples WHERE result_end_mileage IS NOT NULL "
				+ "), valid_legs AS ( "
				+ "  SELECT leg, conveyor_id, st, en, MIN(date_trunc('month', collection_date)) AS month "
				+ "  FROM legs WHERE " + DashboardAdvancedRepository.validLeg("st", "en")
				+ "  GROUP BY leg, conveyor_id, st, en "
				+ ") "
				+ "SELECT CAST(month AS DATE) AS month, SUM(en - st) AS km, COUNT(*) AS trips "
				+ "FROM valid_legs GROUP BY month ORDER BY month";
		return jdbc.queryForList(sql, f.params().addValue("riderId", riderId));
	}

	// --------- 1) Collectés par type (BI, BS, ...) ----------
	public List<Map<String, Object>> collectedByType(DashboardFilter f, Integer riderId) {

		String sql = "SELECT stype.name AS type_code, COUNT(*) AS cnt FROM sample s "
				+ "JOIN sample_type stype ON stype.id = s.sample_type_id " + SCOPE_JOIN
				+ "WHERE (CAST(:startDate AS date) IS NULL OR CAST(s.collection_date AS DATE) >= CAST(:startDate AS DATE)) "
				+ "  AND (CAST(:endDate   AS date) IS NULL OR CAST(s.collection_date AS DATE) <= CAST(:endDate AS DATE)) " + SCOPE_WHERE
				+ "GROUP BY stype.name";

		return jdbc.queryForList(sql, f.params().addValue("riderId", riderId));
	}

	// --------- 2) Réceptionnés par type ET catégorie labo ----------
	//
	// FIX bug "rejetés sans réceptionnés" : on compte désormais les samples
	// qui ONT été reçus historiquement (deliver_at_*_date IS NOT NULL),
	// indépendamment du statut courant (qui peut avoir évolué vers
	// ACCEPTED / NON_CONFORM / ANALYSIS_DONE). Le lab_kind est dérivé de
	// la table `lab` via destination_lab_id, plus du statut courant.
	//
	// Axe temporel : date effective de dépôt au labo (deliver_at_lab_date
	// ou deliver_at_hub_date selon la cible). Plus cohérent avec rejected
	// (qui filtre sur rejection_date) → received ⊇ rejected garanti.
	public List<Map<String, Object>> receivedByTypeAndLabKind(DashboardFilter f, Integer riderId) {

		// Mapping lab_kind mutuellement exclusif :
		//   - RELAIS : passé par un hub, pas encore arrivé au lab final
		//              (hub_id NOT NULL ET deliver_at_hub_date NOT NULL ET
		//               deliver_at_lab_date NULL)
		//   - DISTRICT/CAT/BM : arrivé au lab final → on lit lab.lab_type
		// Conséquence : somme des 4 colonnes = total reçus dans la fenêtre.
		String sql = "SELECT stype.name AS type_code, CASE "
				+ "         WHEN s.deliver_at_lab_date IS NULL AND s.hub_id IS NOT NULL AND s.deliver_at_hub_date IS NOT NULL THEN 'RELAIS' "
				+ "         WHEN lab.lab_type = 'DISTRICT'   THEN 'DISTRICT' "
				+ "         WHEN lab.lab_type = 'CAT'        THEN 'CAT' "
				+ "         WHEN lab.lab_type = 'PLATEFORME' THEN 'BM' "
				+ "         ELSE 'NA' "
				+ "       END AS lab_kind, COUNT(*) AS cnt FROM sample s "
				+ "JOIN sample_type stype ON stype.id = s.sample_type_id "
				+ "LEFT JOIN lab ON lab.id = s.destination_lab_id " + SCOPE_JOIN
				+ "WHERE COALESCE(s.deliver_at_lab_date, s.deliver_at_hub_date) IS NOT NULL "
				+ "  AND (CAST(:startDate AS date) IS NULL OR CAST(COALESCE(s.deliver_at_lab_date, s.deliver_at_hub_date) AS DATE) >= :startDate) "
				+ "  AND (CAST(:endDate   AS date) IS NULL OR CAST(COALESCE(s.deliver_at_lab_date, s.deliver_at_hub_date) AS DATE) <= :endDate) "
				+ SCOPE_WHERE
				+ "GROUP BY stype.name, lab_kind";

		return jdbc.queryForList(sql, f.params().addValue("riderId", riderId));
	}

	// --------- 3) Acceptés par type ----------
	//
	// FIX : même logique que received. On compte les samples qui ONT été
	// acceptés historiquement (accepted_at_*_date IS NOT NULL),
	// indépendamment du statut courant. Axe temporel = date d'acceptation
	// effective.
	public List<Map<String, Object>> acceptedByType(DashboardFilter f, Integer riderId) {

		String sql = "SELECT stype.name AS type_code, COUNT(*) AS cnt FROM sample s "
				+ "JOIN sample_type stype ON stype.id = s.sample_type_id " + SCOPE_JOIN
				+ "WHERE COALESCE(s.accepted_at_lab_date, s.accepted_at_hub_date) IS NOT NULL "
				+ "  AND (CAST(:startDate AS date) IS NULL OR CAST(COALESCE(s.accepted_at_lab_date, s.accepted_at_hub_date) AS DATE) >= :startDate) "
				+ "  AND (CAST(:endDate   AS date) IS NULL OR CAST(COALESCE(s.accepted_at_lab_date, s.accepted_at_hub_date) AS DATE) <= :endDate) "
				+ SCOPE_WHERE
				+ "GROUP BY stype.name";

		return jdbc.queryForList(sql, f.params().addValue("riderId", riderId));
	}

	// --------- 4) Résultats prêts (analysis_done) par type ----------
	public List<Map<String, Object>> resultReadyByType(DashboardFilter f, Integer riderId) {

		String sql = "SELECT stype.name AS type_code, COUNT(*) AS cnt FROM sample s "
				+ "JOIN sample_status ss ON ss.id = s.sample_status_id "
				+ "JOIN sample_type   stype ON stype.id = s.sample_type_id " + SCOPE_JOIN
				// Résultats validés sur la période, quel que soit le statut actuel
				// (déjà récupérés ou remis compris) : même définition que
				// « Analysés » au tableau de bord (cahier VI.4).
				+ "WHERE s.analysis_released_date IS NOT NULL "
				+ "  AND (CAST(:startDate AS date) IS NULL OR CAST(s.analysis_released_date AS DATE) >= :startDate) "
				+ "  AND (CAST(:endDate   AS date) IS NULL OR CAST(s.analysis_released_date AS DATE) <= :endDate) "
				+ SCOPE_WHERE + "GROUP BY stype.name";

		return jdbc.queryForList(sql, f.params().addValue("riderId", riderId));
	}

	// --------- 5) Résultats collectés / déposés par type ----------
	public List<Map<String, Object>> resultCollectedByType(DashboardFilter f, Integer riderId) {

		String sql = "SELECT stype.name AS type_code, COUNT(*) AS cnt FROM sample s "
				+ "JOIN sample_type stype ON stype.id = s.sample_type_id " + SCOPE_JOIN
				+ "WHERE s.result_collection_date IS NOT NULL "
				+ "  AND (CAST(:startDate AS date) IS NULL OR CAST(s.result_collection_date AS DATE) >= :startDate) "
				+ "  AND (CAST(:endDate   AS date) IS NULL OR CAST(s.result_collection_date AS DATE) <= :endDate) "
				+ SCOPE_WHERE + "GROUP BY stype.name";

		return jdbc.queryForList(sql, f.params().addValue("riderId", riderId));
	}

	public List<Map<String, Object>> resultDeliveredByType(DashboardFilter f, Integer riderId) {

		String sql = "SELECT stype.name AS type_code, COUNT(*) AS cnt FROM sample s "
				+ "JOIN sample_type stype ON stype.id = s.sample_type_id " + SCOPE_JOIN
				+ "WHERE s.result_delivery_date IS NOT NULL "
				+ "  AND (CAST(:startDate AS date) IS NULL OR CAST(s.result_delivery_date AS DATE) >= :startDate) "
				+ "  AND (CAST(:endDate   AS date) IS NULL OR CAST(s.result_delivery_date AS DATE) <= :endDate) " + SCOPE_WHERE
				+ "GROUP BY stype.name";

		return jdbc.queryForList(sql, f.params().addValue("riderId", riderId));
	}

	// --------- 6) Rejets & échecs par type ----------
	//
	// FIX : on filtre strictement sur rejection_date IS NOT NULL. L'ancien
	// COALESCE(rejection_date, collection_date) faisait retomber les
	// NON_CONFORM sans rejection_date sur leur date de collecte, ce qui
	// pouvait les compter dans une période qui n'était pas celle du rejet.
	// On filtre aussi sur sample_status pour exclure les samples qui
	// auraient une rejection_date "résiduelle" mais qui sont passés à un
	// autre statut depuis (cas rare mais possible).
	public List<Map<String, Object>> rejectedByType(DashboardFilter f, Integer riderId) {

		String sql = "SELECT stype.name AS type_code, COUNT(*) AS cnt FROM sample s "
				+ "JOIN sample_status ss ON ss.id = s.sample_status_id "
				+ "JOIN sample_type   stype ON stype.id = s.sample_type_id " + SCOPE_JOIN
				+ "WHERE ss.status = 'NON_CONFORM' AND s.rejection_date IS NOT NULL "
				+ "  AND (CAST(:startDate AS date) IS NULL OR CAST(s.rejection_date AS DATE) >= :startDate) "
				+ "  AND (CAST(:endDate   AS date) IS NULL OR CAST(s.rejection_date AS DATE) <= :endDate) "
				+ SCOPE_WHERE + "GROUP BY stype.name";

		return jdbc.queryForList(sql, f.params().addValue("riderId", riderId));
	}

	// FIX : pour failedByType, on s'appuie sur analysis_completed_date
	// strictement non-null (date à laquelle l'échec a été constaté) au
	// lieu d'un COALESCE qui retombait sur des dates antérieures hors
	// période.
	public List<Map<String, Object>> failedByType(DashboardFilter f, Integer riderId) {

		String sql = "SELECT stype.name AS type_code, COUNT(*) AS cnt FROM sample s "
				+ " JOIN sample_status ss ON ss.id = s.sample_status_id "
				+ " JOIN sample_type   stype ON stype.id = s.sample_type_id " + SCOPE_JOIN
				+ " WHERE ss.status = 'ANALYSIS_FAILED' AND s.analysis_completed_date IS NOT NULL "
				+ " AND (CAST(:startDate AS date) IS NULL OR CAST(s.analysis_completed_date AS DATE) >= :startDate) "
				+ " AND (CAST(:endDate   AS date) IS NULL OR CAST(s.analysis_completed_date AS DATE) <= :endDate) "
				+ SCOPE_WHERE + "GROUP BY stype.name";

		return jdbc.queryForList(sql, f.params().addValue("riderId", riderId));
	}

	// --------- 7) TAT médian par type d'échantillon ----------
	// Définition canonique du TAT (alignée sur dashboard) :
	//   TAT = result_delivery_date - collection_date
	// PERCENTILE_CONT ignore les NULL → les samples sans result_delivery_date
	// ne sont pas comptés. Cohorte = collectés dans la fenêtre.
	public List<Map<String, Object>> tatMedianDaysByType(DashboardFilter f, Integer riderId) {

		String sql = "SELECT stype.name AS type_code, "
				+ "       PERCENTILE_CONT(0.5) WITHIN GROUP (ORDER BY " + TatSql.DAYS + ") AS median_days "
				+ "FROM sample s "
				+ "JOIN sample_type stype ON stype.id = s.sample_type_id " + SCOPE_JOIN
				+ "WHERE (CAST(:startDate AS date) IS NULL OR CAST(s.collection_date AS DATE) >= :startDate) "
				+ "  AND (CAST(:endDate   AS date) IS NULL OR CAST(s.collection_date AS DATE) <= :endDate) "
				+ SCOPE_WHERE
				+ "GROUP BY stype.name";

		return jdbc.queryForList(sql, f.params().addValue("riderId", riderId));
	}
}
