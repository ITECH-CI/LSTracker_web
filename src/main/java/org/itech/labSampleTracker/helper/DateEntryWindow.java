package org.itech.labSampleTracker.helper;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.itech.labSampleTracker.entities.Sample;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Fenêtre de saisie des dates d'étape (docs/API_REFERENTIELS.md) :
 * <ul>
 * <li>saisie web : entre le début du jour J−N et maintenant (5 minutes de
 * tolérance) ;</li>
 * <li>synchronisation : seules les dates impossibles sont refusées (futur au
 * delà de 24 heures) ; une date antérieure à J−N est acceptée et inscrite
 * dans la liste des dates à vérifier ;</li>
 * <li>dans les deux cas, aucune date antérieure au 1er janvier 2024
 * (garde-fou absolu).</li>
 * </ul>
 * La date de prélèvement est une date clinique (un DBS peut attendre
 * longtemps au site) : elle échappe à la fenêtre, mais doit être antérieure
 * ou égale à la date de collecte, postérieure au 1er janvier 2024 et jamais
 * dans le futur.
 * Seules les dates saisies ou modifiées sont contrôlées : les données
 * existantes ne sont pas remises en cause. N vient de la propriété
 * {@code lstracker.saisie.fenetre-jours} (30 par défaut).
 */
@Component
public class DateEntryWindow {

	/** Mise en service : plancher absolu, comme SampleDateValidator. */
	static final Instant FLOOR = LocalDate.of(2024, 1, 1).atStartOfDay(ZoneId.systemDefault()).toInstant();
	static final Duration WEB_TOLERANCE = Duration.ofMinutes(5);
	static final Duration SYNC_TOLERANCE = Duration.ofHours(24);

	private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

	/** Noms d'étape de la date de prélèvement (collection_date) et de la date de collecte (pickup_date). */
	public static final String SAMPLING = "prélèvement";
	public static final String COLLECTION = "collecte";

	private static final DateTimeFormatter MINUTE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

	private final int days;

	public DateEntryWindow(@Value("${lstracker.saisie.fenetre-jours:30}") int days) {
		this.days = Math.max(0, days);
	}

	public int days() {
		return days;
	}

	/** Saisie web : message d'erreur pour une date d'étape hors fenêtre, ou vide. */
	public Optional<String> webError(String step, Date value) {
		return webError(step, value, Instant.now(), days, ZoneId.systemDefault());
	}

	/** Synchronisation : message d'erreur pour une date impossible, ou vide. */
	public Optional<String> syncError(String step, Date value) {
		return syncError(step, value, Instant.now());
	}

	/**
	 * Date acceptée mais antérieure à la fenêtre : à inscrire dans la liste des
	 * dates à vérifier. Jamais pour la date de prélèvement, hors fenêtre.
	 */
	public boolean beforeWindow(String step, Date value) {
		return !SAMPLING.equals(step) && value != null
				&& value.toInstant().isBefore(windowStart(Instant.now(), days, ZoneId.systemDefault()));
	}

	static Instant windowStart(Instant now, int days, ZoneId zone) {
		return now.atZone(zone).toLocalDate().minusDays(days).atStartOfDay(zone).toInstant();
	}

	static Optional<String> webError(String step, Date value, Instant now, int days, ZoneId zone) {
		Optional<String> impossible = commonError(step, value, now, WEB_TOLERANCE, zone);
		if (impossible.isPresent() || SAMPLING.equals(step)) {
			return impossible;
		}
		Instant start = windowStart(now, days, zone);
		if (value != null && value.toInstant().isBefore(start)) {
			return Optional.of("La date de " + step + " (" + day(value, zone) + ") est antérieure à la fenêtre de saisie de "
					+ days + " jours : au plus tôt le " + DAY.format(start.atZone(zone)) + ".");
		}
		return Optional.empty();
	}

	static Optional<String> syncError(String step, Date value, Instant now) {
		return commonError(step, value, now, SYNC_TOLERANCE, ZoneId.systemDefault());
	}

	private static Optional<String> commonError(String step, Date value, Instant now, Duration tolerance,
			ZoneId zone) {
		if (value == null) {
			return Optional.empty();
		}
		Instant v = value.toInstant();
		if (v.isBefore(FLOOR)) {
			return Optional.of("La date de " + step + " (" + day(value, zone)
					+ ") est antérieure au 1er janvier 2024.");
		}
		if (v.isAfter(now.plus(tolerance))) {
			return Optional.of("La date de " + step + " (" + day(value, zone) + ") est dans le futur.");
		}
		return Optional.empty();
	}

	private static String day(Date value, ZoneId zone) {
		return DAY.format(value.toInstant().atZone(zone));
	}

	/** Dates d'étape d'un échantillon, avec le nom de l'étape. */
	public static Map<String, Date> stepDates(Sample s) {
		Map<String, Date> m = new LinkedHashMap<>();
		m.put(SAMPLING, s.getCollectionDate());
		m.put(COLLECTION, s.getPickupDate());
		m.put("dépôt au labo relais", s.getDeliverAtHubDate());
		m.put("acceptation au labo relais", s.getAcceptedAtHubDate());
		m.put("dépôt au labo", s.getDeliverAtLabDate());
		m.put("acceptation au labo", s.getAcceptedAtLabDate());
		m.put("fin d'analyse", s.getAnalysisCompletedDate());
		m.put("validation biologique", s.getAnalysisReleasedDate());
		m.put("récupération des résultats", s.getResultCollectionDate());
		m.put("remise des résultats", s.getResultDeliveryDate());
		m.put("rejet", s.getRejectionDate());
		return m;
	}

	/** Dates saisies ou modifiées entre deux états (à la seconde près). */
	public static Map<String, Date> changed(Map<String, Date> before, Map<String, Date> after) {
		Map<String, Date> out = new LinkedHashMap<>();
		after.forEach((step, value) -> {
			Date old = before == null ? null : before.get(step);
			if (value != null && (old == null || old.getTime() / 1000 != value.getTime() / 1000)) {
				out.put(step, value);
			}
		});
		return out;
	}

	/**
	 * Première erreur de saisie web parmi les dates modifiées, ou vide.
	 * {@code sampling} et {@code collection} : dates de prélèvement et de
	 * collecte de l'échantillon après la saisie.
	 */
	public Optional<String> firstWebError(Map<String, Date> changedDates, Date sampling, Date collection) {
		return changedDates.entrySet().stream().map(e -> webError(e.getKey(), e.getValue()))
				.filter(Optional::isPresent).map(Optional::get).findFirst()
				.or(() -> samplingAfterCollection(changedDates, sampling, collection, ZoneId.systemDefault()));
	}

	/** Première erreur de synchronisation parmi les dates modifiées, ou vide. */
	public Optional<String> firstSyncError(Map<String, Date> changedDates, Date sampling, Date collection) {
		return changedDates.entrySet().stream().map(e -> syncError(e.getKey(), e.getValue()))
				.filter(Optional::isPresent).map(Optional::get).filter(Objects::nonNull).findFirst()
				.or(() -> samplingAfterCollection(changedDates, sampling, collection, ZoneId.systemDefault()));
	}

	/**
	 * Date de prélèvement postérieure à la date de collecte, contrôlée quand
	 * l'une des deux est saisie ou modifiée.
	 */
	static Optional<String> samplingAfterCollection(Map<String, Date> changedDates, Date sampling,
			Date collected, ZoneId zone) {
		if (!changedDates.containsKey(SAMPLING) && !changedDates.containsKey(COLLECTION)) {
			return Optional.empty();
		}
		if (sampling == null || collected == null || sampling.getTime() / 1000 <= collected.getTime() / 1000) {
			return Optional.empty();
		}
		return Optional.of("La date de prélèvement (" + MINUTE.format(sampling.toInstant().atZone(zone))
				+ ") est postérieure à la date de collecte (" + MINUTE.format(collected.toInstant().atZone(zone)) + ").");
	}
}
