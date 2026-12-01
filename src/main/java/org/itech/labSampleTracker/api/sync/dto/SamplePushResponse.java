package org.itech.labSampleTracker.api.sync.dto;

import java.util.ArrayList;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Réponse de /api_v2/sync/samples/push : échantillons enregistrés
 * ({@code mapped}) et échantillons refusés un par un ({@code rejected}), cf.
 * docs/API_REFERENTIELS.md.
 */
@NoArgsConstructor @AllArgsConstructor @Getter @Setter
public class SamplePushResponse {
    private List<MappedId> mapped = new ArrayList<>();
    private List<Rejected> rejected = new ArrayList<>();

    public SamplePushResponse(List<MappedId> mapped) {
        this.mapped = mapped;
    }

    @NoArgsConstructor @AllArgsConstructor @Getter @Setter @Builder
    public static class MappedId {
        private String uuid;
        private String external_id; // id serveur renvoyé en string
    }

    /** Refus d'un échantillon : code stable et message à afficher tel quel. */
    @NoArgsConstructor @AllArgsConstructor @Getter @Setter
    public static class Rejected {
        public static final String TRANSITION_NOT_ALLOWED = "TRANSITION_NOT_ALLOWED";
        public static final String DATE_OUT_OF_WINDOW = "DATE_OUT_OF_WINDOW";

        private String uuid;
        private String code;
        private String message;
    }
}
