package org.itech.labSampleTracker.api.meta;

import java.util.List;

public class MetaDtos {

	public record LabDto(Long id, String name, String labType) {
	}

	public record CircuitDto(Long id, String name) {
	}

	public record SiteDto(Long id, String name, String dhisCode) {
	}

	public record RejectionTypeDto(Long id, String name) {
	}

	public record CircuitSiteDto(Long circuitId, Long siteId) {
	}

	/**
	 * Élément d'un référentiel administrable (natures du bilan, natures du
	 * prélèvement) : actifs et désactivés, triés par {@code order} puis
	 * {@code label} (docs/API_REFERENTIELS.md).
	 */
	public record ReferenceDto(Long id, String code, String label, boolean active, int order) {
	}

	/**
	 * {@code labs} = labos que l'utilisateur peut choisir à la saisie ;
	 * {@code allLabs} = référentiel complet, pour afficher le nom et le type de
	 * n'importe quel labo référencé par un échantillon.
	 */
	public record MetaFullResponse(String version, List<LabDto> labs, List<CircuitDto> circuits, List<SiteDto> sites,
			List<RejectionTypeDto> rejectionTypes, List<CircuitSiteDto> circuitSites, List<LabDto> allLabs,
			List<ReferenceDto> sampleTypes, List<ReferenceDto> sampleNatures, int entryWindowDays) {
	}
}