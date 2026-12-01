package org.itech.labSampleTracker.dao;

import java.util.Date;
import java.util.List;

import org.itech.labSampleTracker.entities.ProcedureDocument;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ProcedureDocumentRepository extends JpaRepository<ProcedureDocument, Integer> {

	/** Métadonnées sans le contenu du fichier. */
	interface Info {
		Integer getId();

		String getTitle();

		String getDescription();

		String getFileName();

		Long getSizeBytes();

		Integer getDisplayOrder();

		Boolean getIsActive();

		Date getUploadedAt();

		String getUploadedBy();
	}

	String INFO = "SELECT d.id AS id, d.title AS title, d.description AS description, d.fileName AS fileName, "
			+ "d.sizeBytes AS sizeBytes, d.displayOrder AS displayOrder, d.isActive AS isActive, "
			+ "d.uploadedAt AS uploadedAt, d.uploadedBy AS uploadedBy FROM ProcedureDocument d ";

	/** Tous les documents (administration), dans l'ordre d'affichage. */
	@Query(INFO + "ORDER BY d.displayOrder, d.title, d.id")
	List<Info> findAllInfo();

	/** Documents actifs (menu Aide), dans l'ordre d'affichage. */
	@Query(INFO + "WHERE d.isActive = TRUE ORDER BY d.displayOrder, d.title, d.id")
	List<Info> findActiveInfo();
}
