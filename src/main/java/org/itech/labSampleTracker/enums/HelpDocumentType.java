package org.itech.labSampleTracker.enums;

import java.util.Arrays;
import java.util.Optional;

/**
 * Manuel d'aide unique téléversable (manuel utilisateur). Les manuels de
 * procédure, plusieurs, sont des {@code ProcedureDocument}. {@code fallback} : fichier
 * livré avec l'application, servi tant qu'aucune version n'a été téléversée.
 */
public enum HelpDocumentType {
	USER_MANUAL("manuel-utilisateur", "Manuel utilisateur", "/pdf/Manuel_user_Septembre_2025_vf.pdf");

	private final String slug;
	private final String label;
	private final String fallback;

	HelpDocumentType(String slug, String label, String fallback) {
		this.slug = slug;
		this.label = label;
		this.fallback = fallback;
	}

	public String getSlug() {
		return slug;
	}

	public String getLabel() {
		return label;
	}

	public String getFallback() {
		return fallback;
	}

	public static Optional<HelpDocumentType> fromSlug(String slug) {
		return Arrays.stream(values()).filter(t -> t.slug.equals(slug)).findFirst();
	}
}
