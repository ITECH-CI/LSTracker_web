package org.itech.labSampleTracker.config;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;

/**
 * Au démarrage, signale les uuid portés par plusieurs échantillons (vue
 * sample_uuid_duplicates) : tant qu'il en reste, la contrainte d'unicité de
 * sample.uuid n'est pas posée (changeset 013-sample-uuid-unique), et le mobile
 * risque de confondre ces échantillons. Rien n'est corrigé automatiquement.
 */
@Component
@RequiredArgsConstructor
public class SampleUuidDuplicatesCheck implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(SampleUuidDuplicatesCheck.class);

	/** Nombre d'uuid cités en exemple dans l'avertissement. */
	static final int EXAMPLES = 10;

	private final NamedParameterJdbcTemplate jdbc;

	@Override
	public void run(ApplicationArguments args) {
		try {
			warning(jdbc).ifPresent(log::warn);
		} catch (Exception ex) {
			log.warn("Contrôle des uuid d'échantillon en double impossible : {}", ex.getMessage());
		}
	}

	/** Message d'avertissement s'il existe des uuid en double, sinon vide. */
	public static Optional<String> warning(NamedParameterJdbcTemplate jdbc) {
		List<Map<String, Object>> rows = jdbc.queryForList(
				"SELECT uuid, sample_count, sample_ids FROM sample_uuid_duplicates ORDER BY sample_count DESC, uuid",
				Map.of());
		if (rows.isEmpty()) {
			return Optional.empty();
		}
		String examples = rows.stream().limit(EXAMPLES)
				.map(r -> r.get("uuid") + " (échantillons " + r.get("sample_ids") + ")")
				.collect(Collectors.joining(" ; "));
		return Optional.of(rows.size() + " uuid d'échantillon portés par plusieurs échantillons (vue "
				+ "sample_uuid_duplicates) : contrainte d'unicité de sample.uuid non posée, elle le sera au "
				+ "démarrage suivant une fois les doublons traités. " + examples);
	}
}
