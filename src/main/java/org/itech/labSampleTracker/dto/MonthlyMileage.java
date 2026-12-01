package org.itech.labSampleTracker.dto;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Kilométrage d'un mois de la période d'un rapport : somme des trajets
 * exploitables et nombre de ces trajets (règle du tableau de bord, voir
 * {@code DashboardAdvancedRepository.validLeg}).
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MonthlyMileage {

	private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.FRENCH);

	/** Premier jour du mois. */
	private LocalDate month;
	private long km;
	private long trips;

	/** Kilomètres affichés : « 1 284 ». */
	public String getKmText() {
		return format(km);
	}

	/** Nombre de trajets affiché. */
	public String getTripsText() {
		return format(trips);
	}

	/**
	 * Entier au format français, milliers séparés par une espace insécable
	 * ordinaire : l'espace fine de la locale française n'existe pas dans la
	 * police des rapports PDF.
	 */
	public static String format(long n) {
		return java.text.NumberFormat.getIntegerInstance(Locale.FRANCE).format(n).replace('\u202f', '\u00a0');
	}

	/** Libellé affiché : « Novembre 2026 ». */
	public String getLabel() {
		if (month == null) {
			return "";
		}
		String s = month.format(MONTH);
		return Character.toUpperCase(s.charAt(0)) + s.substring(1);
	}
}
