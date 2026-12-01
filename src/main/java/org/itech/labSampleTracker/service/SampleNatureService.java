package org.itech.labSampleTracker.service;

import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.itech.labSampleTracker.dao.SampleNatureRepository;
import org.itech.labSampleTracker.entities.SampleNature;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;

/**
 * Référentiel des natures du prélèvement : rattachement des textes saisis et
 * administration (création, modification, activation, jamais de suppression).
 */
@Service
@RequiredArgsConstructor
@Transactional
public class SampleNatureService {

	private final SampleNatureRepository repo;

	/** Identifiant de la nature correspondant au texte saisi, ou null s'il n'y en a pas. */
	@Transactional(readOnly = true)
	public Integer resolveId(String entered) {
		if (StringUtils.isBlank(entered)) {
			return null;
		}
		return repo.findByEnteredValue(entered).map(SampleNature::getId).orElse(null);
	}

	@Transactional(readOnly = true)
	public List<SampleNature> findAllOrdered() {
		return repo.findAllOrdered();
	}

	@Transactional(readOnly = true)
	public SampleNature getOne(Integer id) {
		return repo.findById(id).orElse(null);
	}

	@Transactional(readOnly = true)
	public long countSamples(Integer id) {
		return repo.countSamples(id);
	}

	@Transactional(readOnly = true)
	public List<Object[]> findUnrecognized() {
		return repo.findUnrecognized();
	}

	/**
	 * Création ou modification. Le code est normalisé (majuscules, sans espaces
	 * en début et en fin) et doit rester unique ; le libellé est obligatoire.
	 *
	 * @throws IllegalArgumentException avec un message à afficher
	 */
	public SampleNature save(Integer id, String code, String label, Integer displayOrder, Boolean active) {
		String normalized = SampleNature.normalizeCode(code);
		String cleanLabel = StringUtils.trimToNull(label);
		if (normalized == null) {
			throw new IllegalArgumentException("Le code est obligatoire.");
		}
		if (normalized.length() > 50) {
			throw new IllegalArgumentException("Le code ne doit pas dépasser 50 caractères.");
		}
		if (cleanLabel == null) {
			throw new IllegalArgumentException("Le libellé est obligatoire.");
		}
		repo.findByCode(normalized).filter(other -> !other.getId().equals(id)).ifPresent(other -> {
			throw new IllegalArgumentException("Le code « " + normalized + " » est déjà utilisé.");
		});
		SampleNature n = id == null ? new SampleNature() : repo.findById(id)
				.orElseThrow(() -> new IllegalArgumentException("Nature du prélèvement introuvable."));
		n.setCode(normalized);
		n.setLabel(cleanLabel);
		n.setDisplayOrder(displayOrder == null ? 0 : displayOrder);
		n.setIsActive(active == null ? Boolean.TRUE : active);
		return repo.save(n);
	}

	public void setActive(Integer id, boolean active) {
		SampleNature n = repo.findById(id)
				.orElseThrow(() -> new IllegalArgumentException("Nature du prélèvement introuvable."));
		n.setIsActive(active);
		repo.save(n);
	}
}
