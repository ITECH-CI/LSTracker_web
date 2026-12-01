package org.itech.labSampleTracker.api.sync;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.commons.lang3.ObjectUtils;
import org.itech.labSampleTracker.api.sync.dto.SampleDto;
import org.itech.labSampleTracker.api.sync.dto.SamplePushResponse;
import org.itech.labSampleTracker.api.sync.dto.SampleUpsertItem;
import org.itech.labSampleTracker.dao.SampleRepository;
import org.itech.labSampleTracker.dao.UserScopeRepository;
import org.itech.labSampleTracker.dao.SampleStatusRepository;
import org.itech.labSampleTracker.dao.SampleTypeRepository;
import org.itech.labSampleTracker.entities.AppUser;
import org.itech.labSampleTracker.entities.Sample;
import org.itech.labSampleTracker.entities.SampleRejection;
import org.itech.labSampleTracker.entities.SampleRetrieving;
import org.itech.labSampleTracker.entities.SampleStatus;
import org.itech.labSampleTracker.entities.SampleType;
import org.itech.labSampleTracker.helper.DateEntryWindow;
import org.itech.labSampleTracker.security.SampleTransitionPolicy;
import org.itech.labSampleTracker.entities.Site;
import org.itech.labSampleTracker.enums.UserType;
import org.itech.labSampleTracker.helper.DateUtils;
import org.itech.labSampleTracker.helper.SampleDateValidator;
import org.itech.labSampleTracker.service.SampleRejectionService;
import org.itech.labSampleTracker.service.SampleRetrievingService;
import org.itech.labSampleTracker.service.security.UserScopeService;
import org.itech.labSampleTracker.service.security.UserScopeService.Scope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SampleSyncService {

	private static final Logger log = LoggerFactory.getLogger(SampleSyncService.class);

	@Autowired
	private org.itech.labSampleTracker.helper.DateEntryWindow dateEntryWindow;

	@Autowired
	private org.itech.labSampleTracker.dao.SampleDateReviewRepository dateReviewRepo;

	@Autowired
	private org.itech.labSampleTracker.service.SampleNatureService sampleNatureService;

	@Autowired
	private SampleRepository sampleRepo;
	@Autowired
	private SampleTypeRepository typeRepo;
	@Autowired
	private SampleStatusRepository statusRepo;
	@Autowired
	private SampleRejectionService rejectionService;

	@Autowired
	private SampleRetrievingService retrievingService;

	@Autowired
	private UserScopeService userScopeService;

	@Autowired
	private UserScopeRepository userScopeRepo;

	@Transactional
	public SamplePushResponse upsertFromMobile(List<SampleUpsertItem> items, AppUser user) {
		final SamplePushResponse response = new SamplePushResponse();
		if (items == null || items.isEmpty()) {
			log.info("sync.push received empty batch");
			return response;
		}
		final int total = items.size();
		log.info("sync.push starting batch of {} item(s)", total);
		final List<SamplePushResponse.MappedId> mapped = response.getMapped();
		// Étapes permises selon le profil (rôle ou type du compte).
		final SampleTransitionPolicy.Profile profile = SampleTransitionPolicy.profileOf(user);
		int skippedNoUuid = 0;
		int created = 0;
		int updated = 0;
		// Labos autorisés pour un convoyeur (null = pas de contrôle). Un labo hors
		// périmètre est accepté mais journalisé : une saisie faite hors ligne avec
		// d'anciennes métadonnées ne doit pas être perdue.
		final Set<Integer> riderLabIds = isRider(user)
				? new HashSet<>(userScopeRepo.findRiderLabIds(user.getId()))
				: null;

		for (SampleUpsertItem it : items) {
			if (it.getUuid() == null || it.getUuid().isBlank()) {
				skippedNoUuid++;
				log.warn("sync.push skipping item without uuid (external_id={})", it.getExternal_id());
				continue;
			}

			Sample s = resolveExisting(it);
			boolean isNew = (s == null);

			// Contrôle des étapes avant toute écriture : un refus ne touche ni
			// l'échantillon ni le reste du lot.
			final SampleTransitionPolicy.Before before = isNew ? null : before(s);
			// Pas de recul par synchronisation : une copie qui ramène l'échantillon
			// à une étape antérieure garde le statut et les dates ultérieures du
			// serveur ; le reste de l'envoi est traité normalement.
			if (before != null && SampleTransitionPolicy.goesBack(before.status(), it.getSample_status())) {
				log.info("sync.push recul ignoré (user={}, uuid={}) : statut serveur {}, statut reçu {}",
						user != null ? user.getLogin() : null, it.getUuid(), before.status(), it.getSample_status());
				holdBack(it, before);
			}
			final SampleTransitionPolicy.Requested requested = requested(it);
			final String refusal = SampleTransitionPolicy
					.refusal(profile, before, SampleTransitionPolicy.stepsOf(before, requested)).orElse(null);
			if (refusal != null) {
				response.getRejected().add(new SamplePushResponse.Rejected(it.getUuid(),
						SamplePushResponse.Rejected.TRANSITION_NOT_ALLOWED, refusal));
				log.warn("sync.push refusé (user={}, profil={}, uuid={}) : {}",
						user != null ? user.getLogin() : null, profile, it.getUuid(), refusal);
				continue;
			}
			// Dates saisies ou modifiées : seules les dates impossibles sont
			// refusées (saisie hors ligne parfois tardive).
			final Map<String, Date> enteredDates = DateEntryWindow.changed(before == null ? null : datesOf(before),
					datesOf(requested));
			final Date sampledOn = requested.collection() != null ? requested.collection()
					: (before != null ? before.collection() : null);
			final Date collectedOn = requested.pickup() != null ? requested.pickup()
					: (before != null && before.pickup() != null ? before.pickup()
							: DateUtils.parseIsoDateTimeOrNull(it.getCreated_at()));
			final String dateError = dateEntryWindow.firstSyncError(enteredDates, sampledOn, collectedOn).orElse(null);
			if (dateError != null) {
				response.getRejected().add(new SamplePushResponse.Rejected(it.getUuid(),
						SamplePushResponse.Rejected.DATE_OUT_OF_WINDOW, dateError));
				log.warn("sync.push date refusée (user={}, uuid={}) : {}",
						user != null ? user.getLogin() : null, it.getUuid(), dateError);
				continue;
			}
			if (isNew) {
				s = new Sample();
				s.setUuid(it.getUuid());
				s.setCreatedAt(new Date());
				created++;
			} else {
				updated++;
			}

			// sample_retrieving to support legacy method
			SampleRetrieving sr;
			final Long sampleRetrievingId = ObjectUtils.isNotEmpty(s.getSampleRetrievingId())
					? s.getSampleRetrievingId().longValue()
					: null;

			if (ObjectUtils.isNotEmpty(sampleRetrievingId)) {
				sr = retrievingService.getOne(sampleRetrievingId.intValue());

				if (ObjectUtils.isEmpty(sr)) {
					sr = new SampleRetrieving();
				}
			} else {
				sr = new SampleRetrieving();
			}

			if (ObjectUtils.isNotEmpty(it.getFrom_site_id()))
				sr.setSiteId(it.getFrom_site_id().intValue());

			if (ObjectUtils.isNotEmpty(it.getPickup_date()))
				sr.setSampleRetrieveDate(DateUtils.parseIsoDateTimeOrNull(it.getPickup_date()));
			else
				sr.setSampleRetrieveDate(DateUtils.parseIsoDateTimeOrNull(it.getCreated_at()));

			sr.setEnteredDate(DateUtils.parseIsoDateTimeOrNull(it.getCreated_at()));
			if (ObjectUtils.isNotEmpty(it.getSample_conveyor()))
				sr.setAppUserId(it.getSample_conveyor().intValue());

			sr = retrievingService.create(sr);
			s.setSampleRetrieving(sr);
			s.setSampleRetrievingId(sr.getId());

			// Identifiants textuels
			s.setSampleIdentifier(nullIfBlank(it.getSample_identifier()));
			s.setPatientIdentifier(nullIfBlank(it.getPatient_identifier()));

			if (notBlank(it.getSample_type())) {
				SampleType st = typeRepo.findByName(it.getSample_type().trim());
				if (ObjectUtils.isNotEmpty(st)) {
					s.setSampleTypeId(st.getId());
				}
			}
			if (notBlank(it.getSample_status())) {
				SampleStatus st = statusRepo.findByStatus(it.getSample_status().trim());
				if (ObjectUtils.isNotEmpty(st)) {
					s.setSampleStatusId(st.getId());
				}
			}

			if (it.getDestination_lab_id() != null) {
				Integer labId = it.getDestination_lab_id().intValue();
				warnIfLabOutOfScope(riderLabIds, labId, s.getDestinationLabId(), "destination", it, user);
				s.setDestinationLabId(labId);
			}
			if (it.getDelivered_lab_id() != null) {
				Integer labId = it.getDelivered_lab_id().intValue();
				warnIfLabOutOfScope(riderLabIds, labId, s.getLabId(), "dépôt", it, user);
				s.setLabId(labId);
			}

			if (it.getFrom_site_id() != null)
				s.setRequesterSiteId(it.getFrom_site_id().longValue());
			if (it.getFrom_site_name() != null)
				s.setRequesterSiteName(it.getFrom_site_name());
			if (it.getFrom_site_code() != null)
				s.setRequesterSiteCode(it.getFrom_site_code());

			// Kilométrages
			s.setCollectionStartMileage(it.getStart_mileage());
			s.setCollectionEndMileage(it.getEnd_mileage());
			s.setResultStartMileage(it.getResult_start_mileage());
			s.setResultEndMileage(it.getResult_end_mileage());

			// Natures / num labo
			s.setLabNumber(nullIfBlank(it.getLab_number()));

			// Nature du prélèvement : le texte reçu est gardé tel quel et rattaché
			// au référentiel s'il correspond à un code (casse et espaces ignorés).
			// Un texte inconnu n'est pas refusé : il est signalé dans le journal.
			if (it.getSample_nature() != null) {
				s.setSampleNature(it.getSample_nature());
				s.setSampleNatureId(sampleNatureService.resolveId(it.getSample_nature()));
				if (s.getSampleNatureId() == null && notBlank(it.getSample_nature())) {
					log.warn("sync.push nature du prélèvement inconnue du référentiel (user={}, uuid={}) : « {} »",
							user != null ? user.getLogin() : null, it.getUuid(), it.getSample_nature());
				}
			}

			s.setPickupDate(DateUtils.parseIsoDateTimeOrNull(it.getPickup_date()));
			s.setCollectionDate(DateUtils.parseIsoDateTimeOrNull(it.getCollection_date()));
			s.setDeliverAtLabDate(DateUtils.parseIsoDateTimeOrNull(it.getDelivered_date()));
			s.setAcceptedAtLabDate(DateUtils.parseIsoDateTimeOrNull(it.getAccepted_date()));
			s.setResultCollectionDate(DateUtils.parseIsoDateTimeOrNull(it.getResult_collection_date()));
			s.setResultDeliveryDate(DateUtils.parseIsoDateTimeOrNull(it.getResult_delivered_date()));
			s.setAnalysisCompletedDate(DateUtils.parseIsoDateTimeOrNull(it.getAnalysis_completed_date()));
			s.setAnalysisReleasedDate(DateUtils.parseIsoDateTimeOrNull(it.getAnalysis_released_date()));
			keepServerValues(s, before, profile, it);

			// Autres incohérences de dates (étape avant la collecte, ordre au sein
			// d'une chaîne…) : acceptées mais journalisées, pour ne pas perdre une
			// saisie faite hors ligne ou venant d'une ancienne version de l'app.
			// Les dates impossibles ont été refusées plus haut.
			try {
				SampleDateValidator.validate(s);
			} catch (IllegalArgumentException ex) {
				log.warn("sync.push dates incohérentes (user={}, uuid={}) : {}",
						user != null ? user.getLogin() : null, it.getUuid(), ex.getMessage());
			}

			s.setLastupdatedAt(new Date());
			s = sampleRepo.save(s);

			// Dates antérieures à la fenêtre de saisie : acceptées, journalisées et
			// inscrites dans la liste des dates à vérifier.
			for (Map.Entry<String, Date> d : enteredDates.entrySet()) {
				if (dateEntryWindow.beforeWindow(d.getKey(), d.getValue())) {
					dateReviewRepo.recordOutsideWindow(s.getId(), d.getKey(), d.getValue(), dateEntryWindow.days(),
							user != null ? user.getId() : null);
					log.warn("sync.push date antérieure à la fenêtre de {} jours (user={}, uuid={}) : {} = {}",
							dateEntryWindow.days(), user != null ? user.getLogin() : null, it.getUuid(), d.getKey(),
							d.getValue());
				}
			}

			SampleRejection existingRejection = rejectionService.getOneBySampleId(s.getId());

			boolean hasRejectionData = it.getRejection_type_id() != null;

			if (existingRejection != null && hasRejectionData) {
				if (ObjectUtils.isNotEmpty(it.getRejection_type_id()))
					existingRejection.setSampleRejectionTypeId(it.getRejection_type_id().intValue());
				existingRejection.setComment(it.getRejection_comment());

				existingRejection.setRejectionDate(DateUtils.parseIsoDateTimeOrNull(it.getRejection_date()));

				rejectionService.update(existingRejection);
			} else if (existingRejection != null && !hasRejectionData && profile.canLaboratory()) {
				// Un profil sans droit sur le rejet ne l'efface pas (copie périmée).
				rejectionService.delete(existingRejection.getId());
			} else if (existingRejection == null && hasRejectionData) {
				SampleRejection newRejection = new SampleRejection();
				newRejection.setSample(s);
				newRejection.setSampleId(s.getId());
				if (ObjectUtils.isNotEmpty(it.getRejection_type_id()))
					newRejection.setSampleRejectionTypeId(it.getRejection_type_id().intValue());
				newRejection.setComment(it.getRejection_comment());
				newRejection.setRejectionDate(DateUtils.parseIsoDateTimeOrNull(it.getRejection_date()));
				newRejection.setCreatedAt(new Date());

				rejectionService.create(newRejection);
			}

			mapped.add(SamplePushResponse.MappedId.builder().uuid(it.getUuid()).external_id(String.valueOf(s.getId()))
					.build());
			log.debug("sync.push item processed (uuid={}, id={}, isNew={})", it.getUuid(), s.getId(), isNew);
		}
		log.info("sync.push done : total={}, created={}, updated={}, skippedNoUuid={}, mapped={}, rejected={}",
				total, created, updated, skippedNoUuid, mapped.size(), response.getRejected().size());
		return response;
	}

	/** État de l'échantillon sur le serveur, avant l'application de l'envoi. */
	private SampleTransitionPolicy.Before before(Sample s) {
		String status = s.getSampleStatusId() == null ? null
				: statusRepo.findById(s.getSampleStatusId()).map(SampleStatus::getStatus).orElse(null);
		SampleRejection rejection = rejectionService.getOneBySampleId(s.getId());
		SampleRetrieving sr = s.getSampleRetrievingId() == null ? null
				: retrievingService.getOne(s.getSampleRetrievingId());
		return new SampleTransitionPolicy.Before(status, s.getAcceptedAtLabDate(), s.getLabNumber(),
				s.getAnalysisCompletedDate(), s.getAnalysisReleasedDate(),
				rejection == null ? null : rejection.getSampleRejectionTypeId(),
				rejection == null ? null : rejection.getComment(), rejection == null ? null : rejection.getRejectionDate(),
				s.getCollectionDate(), s.getPickupDate(),
				s.getRequesterSiteId() != null ? s.getRequesterSiteId()
						: (sr != null && sr.getSiteId() != null ? sr.getSiteId().longValue() : null),
				s.getDeliverAtLabDate(), s.getLabId() == null ? null : s.getLabId().longValue(),
				s.getResultCollectionDate(), s.getResultDeliveryDate());
	}

	/**
	 * Envoi qui recule : statut, dates des étapes postérieures à l'étape reçue
	 * et rejet reprennent les valeurs du serveur.
	 */
	private static void holdBack(SampleUpsertItem it, SampleTransitionPolicy.Before b) {
		int requested = SampleTransitionPolicy.rank(it.getSample_status());
		it.setSample_status(b.status());
		if (requested < 3) {
			it.setDelivered_date(DateUtils.toIso(b.delivered()));
		}
		if (requested < 4) {
			it.setAccepted_date(DateUtils.toIso(b.accepted()));
			it.setLab_number(b.labNumber());
		}
		if (requested < 5) {
			it.setAnalysis_completed_date(DateUtils.toIso(b.analysisCompleted()));
			it.setAnalysis_released_date(DateUtils.toIso(b.analysisReleased()));
			it.setRejection_type_id(b.rejectionType() == null ? null : b.rejectionType().longValue());
			it.setRejection_comment(b.rejectionComment());
			it.setRejection_date(DateUtils.toIso(b.rejectionDate()));
		}
		if (requested < 6) {
			it.setResult_collection_date(DateUtils.toIso(b.resultCollection()));
		}
		if (requested < 7) {
			it.setResult_delivered_date(DateUtils.toIso(b.resultDelivery()));
		}
	}

	/** Dates d'étape de l'état serveur, sous les mêmes noms que {@link #datesOf(SampleTransitionPolicy.Requested)}. */
	private static Map<String, Date> datesOf(SampleTransitionPolicy.Before b) {
		Map<String, Date> m = new LinkedHashMap<>();
		m.put(DateEntryWindow.SAMPLING, b.collection());
		m.put(DateEntryWindow.COLLECTION, b.pickup());
		m.put("dépôt au labo", b.delivered());
		m.put("acceptation au labo", b.accepted());
		m.put("fin d'analyse", b.analysisCompleted());
		m.put("validation biologique", b.analysisReleased());
		m.put("récupération des résultats", b.resultCollection());
		m.put("remise des résultats", b.resultDelivery());
		m.put("rejet", b.rejectionDate());
		return m;
	}

	private static Map<String, Date> datesOf(SampleTransitionPolicy.Requested r) {
		Map<String, Date> m = new LinkedHashMap<>();
		m.put(DateEntryWindow.SAMPLING, r.collection());
		m.put(DateEntryWindow.COLLECTION, r.pickup());
		m.put("dépôt au labo", r.delivered());
		m.put("acceptation au labo", r.accepted());
		m.put("fin d'analyse", r.analysisCompleted());
		m.put("validation biologique", r.analysisReleased());
		m.put("récupération des résultats", r.resultCollection());
		m.put("remise des résultats", r.resultDelivery());
		m.put("rejet", r.rejectionDate());
		return m;
	}

	private static SampleTransitionPolicy.Requested requested(SampleUpsertItem it) {
		return new SampleTransitionPolicy.Requested(nullIfBlank(it.getSample_status()),
				DateUtils.parseIsoDateTimeOrNull(it.getAccepted_date()), it.getLab_number(),
				DateUtils.parseIsoDateTimeOrNull(it.getAnalysis_completed_date()),
				DateUtils.parseIsoDateTimeOrNull(it.getAnalysis_released_date()),
				it.getRejection_type_id() == null ? null : it.getRejection_type_id().intValue(),
				it.getRejection_comment(), DateUtils.parseIsoDateTimeOrNull(it.getRejection_date()),
				DateUtils.parseIsoDateTimeOrNull(it.getCollection_date()),
				DateUtils.parseIsoDateTimeOrNull(it.getPickup_date()), it.getFrom_site_id(),
				DateUtils.parseIsoDateTimeOrNull(it.getDelivered_date()), it.getDelivered_lab_id(),
				DateUtils.parseIsoDateTimeOrNull(it.getResult_collection_date()),
				DateUtils.parseIsoDateTimeOrNull(it.getResult_delivered_date()));
	}

	/**
	 * Champ envoyé vide par un profil sans droit sur l'étape qui l'a renseigné :
	 * la valeur du serveur est conservée (copie périmée sur le téléphone).
	 */
	private void keepServerValues(Sample s, SampleTransitionPolicy.Before before, SampleTransitionPolicy.Profile profile,
			SampleUpsertItem it) {
		if (before == null) {
			return;
		}
		boolean kept = false;
		if (SampleTransitionPolicy.keepsServerValue(profile, true, s.getAcceptedAtLabDate(), before.accepted())) {
			s.setAcceptedAtLabDate(before.accepted());
			kept = true;
		}
		if (SampleTransitionPolicy.keepsServerValue(profile, true, s.getLabNumber(), before.labNumber())) {
			s.setLabNumber(before.labNumber());
			kept = true;
		}
		if (SampleTransitionPolicy.keepsServerValue(profile, true, s.getAnalysisCompletedDate(),
				before.analysisCompleted())) {
			s.setAnalysisCompletedDate(before.analysisCompleted());
			kept = true;
		}
		if (SampleTransitionPolicy.keepsServerValue(profile, true, s.getAnalysisReleasedDate(),
				before.analysisReleased())) {
			s.setAnalysisReleasedDate(before.analysisReleased());
			kept = true;
		}
		if (SampleTransitionPolicy.keepsServerValue(profile, false, s.getDeliverAtLabDate(), before.delivered())) {
			s.setDeliverAtLabDate(before.delivered());
			kept = true;
		}
		if (SampleTransitionPolicy.keepsServerValue(profile, false, s.getResultCollectionDate(),
				before.resultCollection())) {
			s.setResultCollectionDate(before.resultCollection());
			kept = true;
		}
		if (SampleTransitionPolicy.keepsServerValue(profile, false, s.getResultDeliveryDate(),
				before.resultDelivery())) {
			s.setResultDeliveryDate(before.resultDelivery());
			kept = true;
		}
		if (SampleTransitionPolicy.keepsServerValue(profile, false, s.getCollectionDate(), before.collection())) {
			s.setCollectionDate(before.collection());
			kept = true;
		}
		if (kept) {
			log.info("sync.push valeurs du serveur conservées (profil={}, uuid={}) : champs vides d'une étape non permise",
					profile, it.getUuid());
		}
	}

	@Transactional(readOnly = true)
	public List<SampleDto> pullSince(OffsetDateTime sinceOrNull, AppUser user) {
		final List<Sample> list;
		final Date since = sinceOrNull == null ? null : Date.from(sinceOrNull.toInstant());

		if (ObjectUtils.isEmpty(user)) {
			// Fail-closed : un utilisateur inconnu ne doit voir AUCUN échantillon.
			// On préfère retourner une liste vide plutôt que de risquer une
			// fuite de données par contournement d'authentification.
			log.warn("sync.pull denied : authenticated user not resolved");
			return List.of();
		}
		if (UserScopeService.isNational(user)) {
			// Accès national (administrateur ou niveau central) : tout le pays.
			list = since == null ? sampleRepo.findAll()
					: sampleRepo.findAllForAdminSinceNative(since);
		} else {
			// Non-admin: widen the existing user filter (circuits + labs) with the
			// sites the user can reach through Region/District direct assignments.
			Scope scope = userScopeService.resolve(user.getId());
			List<Integer> extraSites = scope.getSiteIds() == null ? List.of() : scope.getSiteIds();
			boolean hasExtra = !extraSites.isEmpty();
			// Use placeholder when empty so PostgreSQL IN() does not blow up.
			List<Integer> paramSites = hasExtra ? extraSites : List.of(-1);
			list = sampleRepo.findAllForUserSinceWithScopeNative(since, user.getId(), paramSites, hasExtra);
			log.info("sync.pull user={} since={} totalSamples={} extraSiteIds={}",
					user.getId(), since, list.size(), extraSites.size());
		}

		return list.stream().map(this::toDto).collect(Collectors.toList());
	}

	private boolean isRider(AppUser user) {
		if (user == null || "ADMIN".equalsIgnoreCase(user.getRole())) {
			return false;
		}
		String rider = UserType.RIDER.getType();
		return rider.equalsIgnoreCase(user.getRole()) || rider.equalsIgnoreCase(user.getUserType());
	}

	// Ne signale que les valeurs nouvelles : un labo déjà en base (posé par un
	// admin sur le web, par exemple) n'est pas du fait du convoyeur.
	private void warnIfLabOutOfScope(Set<Integer> riderLabIds, Integer labId, Integer currentLabId, String role,
			SampleUpsertItem it, AppUser user) {
		if (riderLabIds == null || riderLabIds.contains(labId) || labId.equals(currentLabId)) {
			return;
		}
		log.warn("sync.push labo de {} hors périmètre du convoyeur (user={}, uuid={}, lab={})", role,
				user.getLogin(), it.getUuid(), labId);
	}

	private Sample resolveExisting(SampleUpsertItem it) {
		if (notBlank(it.getExternal_id())) {
			try {
				Integer id = Integer.valueOf(it.getExternal_id().trim());
				return sampleRepo.findById(id).orElse(null);
			} catch (NumberFormatException ignored) {
			}
		}
		if (notBlank(it.getUuid())) {
			try {
				return sampleRepo.findByUuid(it.getUuid().trim()).orElse(null);
			} catch (Exception ignored) {
			}
		}
		return null;
	}

	private SampleDto toDto(Sample s) {
		String typeCode = null;
		if (s.getSampleType() != null) {
			typeCode = nullIfBlank(s.getSampleType().getName());
		}
		String statusCode = null;
		if (s.getSampleStatusId() != null) {
			SampleStatus sampleStatus = statusRepo.getReferenceById(s.getSampleStatusId());
			if (ObjectUtils.isNotEmpty(sampleStatus))
				statusCode = sampleStatus.getStatus();
		}

		// uuid stable, attribué à la création (Sample.assignUuid) : il n'est
		// jamais généré ici, sinon il changerait à chaque récupération.
		String uuid = s.getUuid();
		Long rejectionType = null;
		String rejectionComment = null;
		Date rejectionDate = null;

		SampleRejection existingRejection = rejectionService.getOneBySampleId(s.getId());

		if (ObjectUtils.isNotEmpty(existingRejection)) {
			rejectionComment = existingRejection.getComment();
			rejectionDate = ObjectUtils.isNotEmpty(existingRejection.getRejectionDate())
					? existingRejection.getRejectionDate()
					: existingRejection.getCreatedAt();
			rejectionType = existingRejection.getSampleRejectionTypeId() != null
					? existingRejection.getSampleRejectionTypeId().longValue()
					: null;
		}

		SampleRetrieving sampleRetrieving = null;
		if (ObjectUtils.isNotEmpty(s.getSampleRetrievingId())) {
			sampleRetrieving = retrievingService.getOne(s.getSampleRetrievingId());
		}

		// Site de l'échantillon, même règle que le tableau de bord : le site de
		// la collecte l'emporte dès qu'il existe (nom, code et identifiant),
		// sinon le site demandeur.
		Site collectionSite = sampleRetrieving != null ? sampleRetrieving.getSite() : null;
		String fromSiteName;
		String fromSiteCode;
		Long fromSiteId;
		if (collectionSite != null) {
			fromSiteName = collectionSite.getName();
			fromSiteCode = collectionSite.getDhisCode();
			fromSiteId = collectionSite.getId() != null ? collectionSite.getId().longValue() : null;
		} else {
			fromSiteName = s.getRequesterSiteName();
			fromSiteCode = s.getRequesterSiteCode();
			fromSiteId = s.getRequesterSiteId();
		}

		// Date d'enlèvement : celle de l'échantillon, sinon celle de la collecte.
		Date pickup = s.getPickupDate() != null ? s.getPickupDate()
				: (sampleRetrieving != null ? sampleRetrieving.getSampleRetrieveDate() : null);
		String pickupDate = DateUtils.toIso(pickup);

		return SampleDto.builder().external_id(String.valueOf(s.getId())).uuid(uuid)
				.sample_conveyor(s.getSampleConveyorId()).referring_sample_id(s.getSampleReferringId())
				.start_mileage(s.getCollectionStartMileage()).end_mileage(s.getCollectionEndMileage())
				.result_start_mileage(s.getResultStartMileage()).result_end_mileage(s.getResultEndMileage())
				.from_site_name(fromSiteName).from_site_code(fromSiteCode).from_site_id(fromSiteId)
				.destination_lab_id(s.getDestinationLabId() != null ? s.getDestinationLabId().longValue() : null)
				.delivered_lab_id(s.getLabId() != null ? s.getLabId().longValue() : null)
				.sample_identifier(s.getSampleIdentifier()).patient_identifier(s.getPatientIdentifier())
				.sample_type(typeCode).sample_nature(s.getSampleNature())
				.collection_date(DateUtils.toIso(s.getCollectionDate())).pickup_date(pickupDate)
				.delivered_date(DateUtils.toIso(s.getDeliverAtLabDate()))
				.accepted_date(DateUtils.toIso(s.getAcceptedAtLabDate())).lab_number(s.getLabNumber())
				.sample_status(statusCode).analysis_completed_date(DateUtils.toIso(s.getAnalysisCompletedDate()))
				.analysis_released_date(DateUtils.toIso(s.getAnalysisReleasedDate()))
				.result_collection_date(DateUtils.toIso(s.getResultCollectionDate()))
				.result_delivered_date(DateUtils.toIso(s.getResultDeliveryDate()))
				.created_at(DateUtils.toIso(s.getCreatedAt())).lastupdated_at(DateUtils.toIso(s.getLastupdatedAt()))
				.rejection_type_id(rejectionType).rejection_comment(rejectionComment)
				.rejection_date(DateUtils.toIso(rejectionDate)).build();
	}

	private static String nullIfBlank(String s) {
		return (s == null || s.isBlank()) ? null : s;
	}

	private static boolean notBlank(String s) {
		return s != null && !s.isBlank();
	}
}
