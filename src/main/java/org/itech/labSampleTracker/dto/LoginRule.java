package org.itech.labSampleTracker.dto;

/**
 * Règle unique de l'identifiant d'un compte, à la création comme au profil :
 * de 5 à 20 lettres ou chiffres.
 */
public final class LoginRule {

	private LoginRule() {
	}

	public static final String PATTERN = "^[0-9a-zA-Z]{5,20}$";

	public static final String MESSAGE = "L'identifiant doit contenir de 5 à 20 caractères, lettres et chiffres "
			+ "uniquement, sans espace, tiret ni caractère spécial.";
}
