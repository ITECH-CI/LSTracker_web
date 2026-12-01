package org.itech.labSampleTracker.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

/** Règles de saisie d'un manuel de procédure. */
class ProcedureDocumentRulesTest {

	@Test
	void titreObligatoireEtLongueursBornees() {
		assertEquals("Le titre est obligatoire.", ProcedureDocumentController.validateMetadata("  ", null));
		assertEquals("Titre trop long (200 caractères au maximum).",
				ProcedureDocumentController.validateMetadata("x".repeat(201), null));
		assertEquals("Description trop longue (1000 caractères au maximum).",
				ProcedureDocumentController.validateMetadata("Collecte", "x".repeat(1001)));
		assertNull(ProcedureDocumentController.validateMetadata("Collecte des échantillons", "Étapes au site"));
	}

	@Test
	void nomDeFichierNettoye() {
		assertEquals("procedure.pdf", ProcedureDocumentController.safeFileName("C:\\docs\\procedure.pdf"));
		assertEquals("manuel-de-procedure.pdf", ProcedureDocumentController.safeFileName(" "));
	}
}
