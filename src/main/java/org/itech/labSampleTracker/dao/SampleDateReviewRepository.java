package org.itech.labSampleTracker.dao;

import java.util.Date;
import java.util.Map;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import lombok.RequiredArgsConstructor;

/** Liste des dates à vérifier (table sample_date_review). */
@Repository
@RequiredArgsConstructor
public class SampleDateReviewRepository {

	private final NamedParameterJdbcTemplate jdbc;

	/** Inscrit une date antérieure à la fenêtre de saisie ; sans effet si elle l'est déjà. */
	public void recordOutsideWindow(Integer sampleId, String step, Date enteredDate, int windowDays, Integer userId) {
		jdbc.update("INSERT INTO sample_date_review (sample_id, step, entered_date, reason, window_days, app_user_id) "
				+ "VALUES (:sample, :step, :date, 'OUTSIDE_WINDOW', :days, :user) "
				+ "ON CONFLICT (sample_id, step, entered_date) DO NOTHING",
				new MapSqlParameterSource(Map.of("sample", sampleId, "step", step, "days", windowDays))
						.addValue("date", new java.sql.Timestamp(enteredDate.getTime()))
						.addValue("user", userId));
	}
}
