package org.itech.labSampleTracker.security;

import java.util.Date;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.itech.labSampleTracker.entities.AppUser;
import org.itech.labSampleTracker.enums.UserRole;
import org.itech.labSampleTracker.enums.UserType;

/**
 * Étapes d'un échantillon autorisées selon le profil (synchronisation mobile
 * et ancienne API) :
 * <ul>
 * <li>étapes de laboratoire (acceptation, rejet, fin d'analyse, analyse
 * échouée, résultat prêt) : refusées à un compte convoyeur ou de
 * consultation ;</li>
 * <li>étapes de convoyeur (collecte, dépôt, récupération et remise des
 * résultats) : refusées à un profil de laboratoire pur ;</li>
 * <li>compte de consultation (rôle de consultation, ou rôle USER sans type
 * convoyeur ni biologiste) : aucune étape ;</li>
 * <li>le dépôt ne se modifie plus une fois l'échantillon réceptionné par le
 * laboratoire (sauf administrateur).</li>
 * </ul>
 * Le profil vient du rôle ou du type du compte, comme ailleurs (beaucoup de
 * convoyeurs ont le rôle USER et le type CONVOYEUR). Le début d'analyse
 * n'est pas enregistré par le serveur : il n'y a rien à contrôler.
 */
public final class SampleTransitionPolicy {

	private SampleTransitionPolicy() {
	}

	public enum Profile {
		ADMIN, LABORATORY, CONVEYOR, CONVEYOR_AND_LABORATORY, CONSULTATION;

		boolean canDo(Step step) {
			return switch (this) {
			case ADMIN, CONVEYOR_AND_LABORATORY -> true;
			case LABORATORY -> step.laboratory;
			case CONVEYOR -> !step.laboratory;
			case CONSULTATION -> false;
			};
		}

		public boolean canLaboratory() {
			return this == ADMIN || this == LABORATORY || this == CONVEYOR_AND_LABORATORY;
		}

		public boolean canConveyor() {
			return this == ADMIN || this == CONVEYOR || this == CONVEYOR_AND_LABORATORY;
		}

		String label() {
			return switch (this) {
			case ADMIN -> "administrateur";
			case LABORATORY -> "de laboratoire";
			case CONVEYOR -> "convoyeur";
			case CONVEYOR_AND_LABORATORY -> "convoyeur et laboratoire";
			case CONSULTATION -> "de consultation";
			};
		}
	}

	public enum Step {
		COLLECTION("collecte", false), DEPOSIT("dépôt au laboratoire", false),
		RESULT_COLLECTION("récupération des résultats", false), RESULT_DELIVERY("remise des résultats", false),
		ACCEPTANCE("acceptation", true), REJECTION("rejet", true), ANALYSIS_DONE("fin d'analyse", true),
		ANALYSIS_FAILED("analyse échouée", true), RESULT_READY("résultat prêt", true),
		TRANSFER("transfert vers un autre laboratoire", true);

		final String label;
		final boolean laboratory;

		Step(String label, boolean laboratory) {
			this.label = label;
			this.laboratory = laboratory;
		}

		public boolean isLaboratory() {
			return laboratory;
		}

		/** Étape portée par un statut, ou null pour un statut inconnu. */
		public static Step ofStatus(String status) {
			if (status == null) {
				return null;
			}
			String s = status.trim();
			if (s.equals("ON_TRANSIT")) {
				return COLLECTION;
			}
			if (s.startsWith("RECEIVED_AT_")) {
				return DEPOSIT;
			}
			if (s.startsWith("ACCEPTED_AT_")) {
				return ACCEPTANCE;
			}
			return switch (s) {
			case "NON_CONFORM" -> REJECTION;
			case "ANALYSIS_DONE" -> ANALYSIS_DONE;
			case "ANALYSIS_FAILED" -> ANALYSIS_FAILED;
			case "RESULT_COLLECTED" -> RESULT_COLLECTION;
			case "RESULT_ON_SITE" -> RESULT_DELIVERY;
			default -> null;
			};
		}
	}

	/**
	 * Rang d'un statut dans le parcours de l'échantillon, pour repérer un
	 * envoi qui le ramènerait en arrière : collecte, dépôt puis acceptation au
	 * labo relais, dépôt puis acceptation au labo, issue de l'analyse (rejet,
	 * analyse terminée ou échouée), récupération puis remise des résultats.
	 * -1 pour un statut inconnu.
	 */
	public static int rank(String status) {
		if (status == null) {
			return -1;
		}
		String s = status.trim();
		return switch (s) {
		case "ON_TRANSIT" -> 0;
		case "RECEIVED_AT_HUB" -> 1;
		case "ACCEPTED_AT_HUB" -> 2;
		case "NON_CONFORM", "ANALYSIS_DONE", "ANALYSIS_FAILED" -> 5;
		case "RESULT_COLLECTED" -> 6;
		case "RESULT_ON_SITE" -> 7;
		default -> s.startsWith("RECEIVED_AT_") ? 3 : s.startsWith("ACCEPTED_AT_") ? 4 : -1;
		};
	}

	/**
	 * Réceptionné par le laboratoire : accepté au labo, ou à un statut
	 * postérieur. L'acceptation au labo relais n'en est pas une : le dépôt au
	 * labo suit. Le dépôt est alors figé.
	 */
	public static boolean receivedAtLab(String status, Date acceptedAtLab) {
		return acceptedAtLab != null || rank(status) >= 4;
	}

	/** Le statut demandé ramènerait l'échantillon à une étape antérieure à celle du serveur. */
	public static boolean goesBack(String serverStatus, String requestedStatus) {
		int server = rank(serverStatus);
		int requested = rank(requestedStatus);
		return server >= 0 && requested >= 0 && requested < server;
	}

	private static final Set<String> CONSULTATION_ROLES = Set.of(UserRole.MANAGER.getRole(),
			UserRole.SUPERVISEUR_REGION.getRole(), UserRole.SUPERVISEUR_DISTRICT.getRole());

	public static Profile profileOf(AppUser user) {
		if (user == null) {
			return Profile.CONSULTATION;
		}
		String role = StringUtils.upperCase(StringUtils.trimToEmpty(user.getRole()));
		String type = StringUtils.upperCase(StringUtils.trimToEmpty(user.getUserType()));
		if (CONSULTATION_ROLES.contains(role)) {
			return Profile.CONSULTATION;
		}
		if (role.equals(UserRole.ADMIN.getRole()) || role.equals(UserRole.SUPER_ADMIN.getRole())
				|| type.equals(UserType.ADMIN.getType())) {
			return Profile.ADMIN;
		}
		boolean lab = role.equals(UserRole.BIOLOGISTE.getRole()) || type.equals(UserType.BIOLOGIST.getType());
		boolean conveyor = role.equals(UserRole.CONVOYEUR.getRole()) || type.equals(UserType.RIDER.getType());
		if (lab && conveyor) {
			return Profile.CONVEYOR_AND_LABORATORY;
		}
		if (lab) {
			return Profile.LABORATORY;
		}
		return conveyor ? Profile.CONVEYOR : Profile.CONSULTATION;
	}

	/** État d'un échantillon sur le serveur, avant l'envoi (null : échantillon nouveau). */
	public record Before(String status, Date accepted, String labNumber, Date analysisCompleted,
			Date analysisReleased, Integer rejectionType, String rejectionComment, Date rejectionDate,
			Date collection, Date pickup, Long fromSite, Date delivered, Long deliveredLab, Date resultCollection,
			Date resultDelivery) {

		/** Réceptionné par le laboratoire (cf. {@link SampleTransitionPolicy#receivedAtLab}). */
		boolean received() {
			return receivedAtLab(status, accepted);
		}
	}

	/** Ce que l'envoi demande, valeurs déjà converties. */
	public record Requested(String status, Date accepted, String labNumber, Date analysisCompleted,
			Date analysisReleased, Integer rejectionType, String rejectionComment, Date rejectionDate,
			Date collection, Date pickup, Long fromSite, Date delivered, Long deliveredLab, Date resultCollection,
			Date resultDelivery) {
	}

	/**
	 * Étapes que l'envoi fait réellement : statut nouveau, ou valeur renseignée
	 * qui diffère de celle du serveur. Une valeur vide n'est pas une étape
	 * (cf. {@link #keepsServerValue}).
	 */
	public static Set<Step> stepsOf(Before before, Requested req) {
		Set<Step> steps = EnumSet.noneOf(Step.class);
		if (before == null) {
			steps.add(Step.COLLECTION);
		}
		Step status = Step.ofStatus(req.status());
		if (status != null && (before == null || !Objects.equals(trim(req.status()), trim(before.status())))) {
			steps.add(status);
		}
		Before b = before != null ? before : new Before(null, null, null, null, null, null, null, null, null, null,
				null, null, null, null, null);
		if (setsNew(req.accepted(), b.accepted()) || setsNew(trim(req.labNumber()), trim(b.labNumber()))) {
			steps.add(Step.ACCEPTANCE);
		}
		if (req.rejectionType() != null && (!Objects.equals(req.rejectionType(), b.rejectionType())
				|| !Objects.equals(trim(req.rejectionComment()), trim(b.rejectionComment()))
				|| setsNew(req.rejectionDate(), b.rejectionDate()))) {
			steps.add(Step.REJECTION);
		}
		if (setsNew(req.analysisCompleted(), b.analysisCompleted())) {
			steps.add(Step.ANALYSIS_DONE);
		}
		if (setsNew(req.analysisReleased(), b.analysisReleased())) {
			steps.add(Step.RESULT_READY);
		}
		if (before != null && (setsNew(req.collection(), b.collection()) || setsNew(req.pickup(), b.pickup())
				|| setsNew(req.fromSite(), b.fromSite()))) {
			steps.add(Step.COLLECTION);
		}
		if (setsNew(req.delivered(), b.delivered()) || setsNew(req.deliveredLab(), b.deliveredLab())) {
			steps.add(Step.DEPOSIT);
		}
		if (setsNew(req.resultCollection(), b.resultCollection())) {
			steps.add(Step.RESULT_COLLECTION);
		}
		if (setsNew(req.resultDelivery(), b.resultDelivery())) {
			steps.add(Step.RESULT_DELIVERY);
		}
		return steps;
	}

	/** Message de refus à afficher, ou vide si l'envoi est permis à ce profil. */
	public static Optional<String> refusal(Profile profile, Before before, Set<Step> steps) {
		Set<Step> forbidden = steps.stream().filter(s -> !profile.canDo(s))
				.collect(Collectors.toCollection(() -> EnumSet.noneOf(Step.class)));
		if (!forbidden.isEmpty()) {
			boolean lab = forbidden.stream().anyMatch(Step::isLaboratory);
			String names = forbidden.stream().map(s -> s.label).collect(Collectors.joining(", "));
			return Optional.of((lab ? "Étape réservée au laboratoire" : "Étape réservée au convoyeur") + " (" + names
					+ ") : refusée pour un compte " + profile.label() + ".");
		}
		if (profile != Profile.ADMIN && before != null && steps.contains(Step.DEPOSIT) && before.received()) {
			return Optional.of("Le dépôt ne peut plus être modifié : l'échantillon a été réceptionné par le laboratoire.");
		}
		return Optional.empty();
	}

	/**
	 * Un profil qui n'a pas le droit d'une étape ne peut pas non plus effacer
	 * ce qu'elle a enregistré : une valeur vide reçue pour un champ de cette
	 * étape laisse la valeur du serveur (copie périmée sur le téléphone).
	 */
	public static boolean keepsServerValue(Profile profile, boolean laboratoryField, Object requested,
			Object serverValue) {
		boolean allowed = laboratoryField ? profile.canLaboratory() : profile.canConveyor();
		return !allowed && requested == null && serverValue != null;
	}

	/** Une valeur renseignée, différente de celle du serveur (dates à la seconde près). */
	static boolean setsNew(Object requested, Object server) {
		if (requested == null) {
			return false;
		}
		if (requested instanceof Date r && server instanceof Date s) {
			return r.getTime() / 1000 != s.getTime() / 1000;
		}
		return !Objects.equals(requested, server);
	}

	private static String trim(String s) {
		return StringUtils.trimToNull(s);
	}
}
