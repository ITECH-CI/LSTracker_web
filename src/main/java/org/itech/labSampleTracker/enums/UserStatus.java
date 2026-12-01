package org.itech.labSampleTracker.enums;

import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * Statut d'un compte, tel que l'affichent la liste et la fiche des
 * utilisateurs : un seul statut, par priorité. Désactivé l'emporte sur
 * verrouillé, qui l'emporte sur « mot de passe à changer ».
 * {@link #SQL_CASE} applique la même règle dans les requêtes.
 */
public enum UserStatus {
	DISABLED("Désactivé", "st-disabled"), LOCKED("Verrouillé", "st-locked"),
	PASSWORD_RESET("Mot de passe à changer", "st-reset"), ACTIVE("Actif", "st-active");

	/** Cause d'un verrouillage par le compteur d'échecs de connexion. */
	public static final String LOCKED_BY_LOGIN_ATTEMPTS = "LOGIN_ATTEMPTS";
	/** Cause d'un verrouillage par un administrateur (cadenas de la liste). */
	public static final String LOCKED_BY_ADMIN = "ADMIN";

	/** Même règle en SQL, sur l'alias {@code u} de app_user. */
	public static final String SQL_CASE = "CASE WHEN NOT u.is_active THEN 'DISABLED' "
			+ "WHEN u.is_locked THEN 'LOCKED' "
			+ "WHEN COALESCE(u.password_reset, FALSE) THEN 'PASSWORD_RESET' ELSE 'ACTIVE' END";

	private final String label;
	private final String cssClass;

	UserStatus(String label, String cssClass) {
		this.label = label;
		this.cssClass = cssClass;
	}

	public String getLabel() {
		return label;
	}

	public String getCssClass() {
		return cssClass;
	}

	public static UserStatus of(Boolean active, Boolean locked, Boolean passwordReset) {
		if (!Boolean.TRUE.equals(active)) {
			return DISABLED;
		}
		if (Boolean.TRUE.equals(locked)) {
			return LOCKED;
		}
		return Boolean.TRUE.equals(passwordReset) ? PASSWORD_RESET : ACTIVE;
	}

	/** Statut d'un code reçu d'un filtre, ou null s'il est vide ou inconnu. */
	public static UserStatus fromCode(String code) {
		if (code == null || code.isBlank()) {
			return null;
		}
		for (UserStatus s : values()) {
			if (s.name().equalsIgnoreCase(code.trim())) {
				return s;
			}
		}
		return null;
	}

	/** Infobulle du statut : cause, date du verrouillage, geste qui rétablit l'accès. */
	public String tooltip(String lockReason, Date lockedAt) {
		switch (this) {
		case DISABLED:
			return "Compte désactivé : connexion impossible. Le bouton d'activation le réactive.";
		case PASSWORD_RESET:
			return "Mot de passe réinitialisé : l'utilisateur doit le changer à sa prochaine connexion.";
		case ACTIVE:
			return "Compte actif.";
		default:
			String when = lockedAt == null ? "" : ", le " + new SimpleDateFormat("dd/MM/yyyy 'à' HH:mm").format(lockedAt);
			String cause;
			if (LOCKED_BY_LOGIN_ATTEMPTS.equals(lockReason)) {
				cause = "Bloqué après 5 échecs de connexion consécutifs" + when + ".";
			} else if (LOCKED_BY_ADMIN.equals(lockReason)) {
				cause = "Verrouillé par un administrateur" + when + ".";
			} else {
				cause = "Verrouillé (5 échecs de connexion ou administrateur), date non enregistrée.";
			}
			return cause + " Le cadenas le déverrouille.";
		}
	}
}
