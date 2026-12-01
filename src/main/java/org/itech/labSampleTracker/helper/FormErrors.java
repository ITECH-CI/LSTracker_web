package org.itech.labSampleTracker.helper;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.springframework.validation.BindingResult;
import org.springframework.validation.ObjectError;

/**
 * Erreurs de validation d'un formulaire, telles qu'on les affiche : le message
 * seul, sans le nom technique de l'objet ni du champ (le message de chaque
 * champ s'affiche aussi sous le champ, via th:errors).
 */
public final class FormErrors {

	private FormErrors() {
	}

	/** Messages des erreurs, sans doublon, dans l'ordre du formulaire. */
	public static List<String> messages(BindingResult result) {
		Set<String> out = new LinkedHashSet<>();
		for (ObjectError e : result.getAllErrors()) {
			if (e.getDefaultMessage() != null && !e.getDefaultMessage().isBlank()) {
				out.add(e.getDefaultMessage());
			}
		}
		return List.copyOf(out);
	}
}
