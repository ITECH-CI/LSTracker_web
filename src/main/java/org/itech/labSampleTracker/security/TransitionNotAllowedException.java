package org.itech.labSampleTracker.security;

/** Étape d'un échantillon refusée au profil du compte (cf. SampleTransitionPolicy). */
public class TransitionNotAllowedException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public TransitionNotAllowedException(String message) {
		super(message);
	}
}
