package org.itech.labSampleTracker.api.controller;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Map;

import org.apache.commons.lang3.ObjectUtils;
import org.itech.labSampleTracker.controller.BaseController;
import org.itech.labSampleTracker.dto.SampleCollectedDTO;
import org.itech.labSampleTracker.entities.Circuit;
import org.itech.labSampleTracker.entities.Lab;
import org.itech.labSampleTracker.entities.Sample;
import org.itech.labSampleTracker.entities.SampleRejection;
import org.itech.labSampleTracker.entities.SampleRetrieving;
import org.itech.labSampleTracker.entities.SampleStatus;
import org.itech.labSampleTracker.entities.SampleType;
import org.itech.labSampleTracker.entities.Site;
import org.itech.labSampleTracker.entities.TrackingEvent;
import org.itech.labSampleTracker.enums.ESampleStatus;
import org.itech.labSampleTracker.enums.LabType;
import org.itech.labSampleTracker.enums.OrgType;
import org.itech.labSampleTracker.enums.TrackingAction;
import org.itech.labSampleTracker.service.CircuitService;
import org.itech.labSampleTracker.service.LabService;
import org.itech.labSampleTracker.service.RideService;
import org.itech.labSampleTracker.service.SampleAtLabService;
import org.itech.labSampleTracker.service.SampleRejectionService;
import org.itech.labSampleTracker.service.SampleRetrievingService;
import org.itech.labSampleTracker.service.SampleService;
import org.itech.labSampleTracker.service.SampleStatusService;
import org.itech.labSampleTracker.service.SampleTypeService;
import org.itech.labSampleTracker.service.SiteService;
import org.itech.labSampleTracker.service.TrackingEventService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import org.itech.labSampleTracker.entities.AppUser;
import org.itech.labSampleTracker.security.SampleTransitionPolicy;
import org.itech.labSampleTracker.security.SampleWrite;
import org.itech.labSampleTracker.security.TransitionNotAllowedException;

import lombok.extern.slf4j.Slf4j;

@RestController
@RequestMapping("/api/tracker") 
@Slf4j
public class TrackingController extends BaseController {

	@Autowired
	RideService rideService;

	@Autowired
	CircuitService circuitService;

	@Autowired
	SampleService sampleService;

	@Autowired
	SampleAtLabService sampleAtLabService;

	@Autowired
	SampleRejectionService rejectionService;

	@Autowired
	SampleRetrievingService retrievingService;

	@Autowired
	TrackingEventService eventService;

	@Autowired
	private SiteService siteService;

	@Autowired
	private SampleTypeService sampleTypeService;

	@Autowired
	private SampleStatusService sampleStatusService;

	@Autowired
	private LabService labService;

	// NOTE: SimpleDateFormat is NOT thread-safe; do not declare it as a field on
	// a singleton controller. Each endpoint constructs its own local instance.

//	@PostMapping("/api_signup")
//	public ResponseEntity<Map<String,Object>> signup(@RequestBody UserDTO userDTO){
//		
//	}

	@GetMapping("/api_login")
	public ResponseEntity<Map<String, Object>> apiLogin() {
		return new ResponseEntity<Map<String, Object>>(this.getCurrentUserInfos(), HttpStatus.OK);
	}

	@PostMapping("/collect_sample_on_site")
	@SampleWrite
	public ResponseEntity<SampleCollectedDTO> collectSampleAtFacility(@jakarta.validation.Valid @RequestBody SampleCollectedDTO collectedSample) {
		requireStep(SampleTransitionPolicy.Step.COLLECTION);
		SimpleDateFormat dateFormat = new SimpleDateFormat("dd/MM/yyyy HH:mm");
		Site requester = siteService.getOne(collectedSample.getSiteId());
		if (ObjectUtils.isEmpty(requester)) {
			requester = new Site();
		}
		Lab destinationLab = labService.getOne(collectedSample.getDestinationLabId());
		if (ObjectUtils.isEmpty(destinationLab)) {
			destinationLab = new Lab();
		}
		try {
			Circuit circuit = circuitService.getOne(collectedSample.getCircuitId());
			if (ObjectUtils.isEmpty(circuit))
				circuit = circuitService.getCircuitByNumber(collectedSample.getCircuitNumber());
			collectedSample.setCircuitId(circuit.getId());
			collectedSample.setStatus(ESampleStatus.ON_TRANSIT.name());

			// create a sampleRetrieving
			SampleRetrieving retrieving = new SampleRetrieving();
			retrieving.setSiteId(collectedSample.getSiteId());
			retrieving.setAppUserId(this.getCurrentUserId());
			retrieving.setSampleRetrieveDate(dateFormat.parse(collectedSample.getCollectionDate()));
			retrieving.setEnteredDate(new Date());
			retrieving = retrievingService.create(retrieving);
			collectedSample.setSampleRetrievingId(retrieving.getId());

			// create a sample
			Sample sample = new Sample();
			SampleType sampleType = sampleTypeService.findByName(collectedSample.getSampleType());
			sample.setSampleTypeId(sampleType.getId());
			sample.setDestinationLabId(
					collectedSample.getDestinationLabId() == 0 ? null : collectedSample.getDestinationLabId());
			sample.setCollectionDate(retrieving.getSampleRetrieveDate());
			sample.setCreatedAt(new Date());
			sample.setPatientIdentifier(collectedSample.getPatientIdentifier());
			sample.setSampleIdentifier(collectedSample.getSampleIdentifier());
			sample.setSampleRetrievingId(retrieving.getId());
			applyStatus(sample, ESampleStatus.ON_TRANSIT.name());
			sample.setRequesterSiteName(requester.getName());
			sample.setDestinationLabName(destinationLab.getLabName());
			sample.setLastupdatedAt(new Date());
			sample.setCollectionStartMileage(collectedSample.getCollectionStartMileage());
			sampleService.create(sample);
			collectedSample.setSampleId(sample.getId());
			collectedSample.setRequesterSiteName(requester.getName());
			collectedSample.setDestinationLabName(destinationLab.getLabName());

			// create a tracking event
			TrackingEvent trackingEvent = new TrackingEvent();
			trackingEvent.setAppUserId(this.getCurrentUserId());
			trackingEvent.setSampleId(sample.getId());
			trackingEvent.setCreatedAt(new Date());
			trackingEvent.setEventType(TrackingAction.COLLECT_SAMPLE_AT_FACILITY.name());
			trackingEvent.setMileage(collectedSample.getCollectionStartMileage());
			trackingEvent.setOrgId(collectedSample.getSiteId());
			trackingEvent.setOrgType(OrgType.SITE.name());
			eventService.create(trackingEvent);

		} catch (Exception e) {
			log.error("TrackingController operation failed: {}", e.getMessage(), e);
			return new ResponseEntity<>(collectedSample, HttpStatus.INTERNAL_SERVER_ERROR);
		}
		return new ResponseEntity<>(collectedSample, HttpStatus.CREATED);
	}

	@PostMapping("/deliver_sample_at_hub")
	@SampleWrite
	public ResponseEntity<SampleCollectedDTO> deliverSampleAtHub(@jakarta.validation.Valid @RequestBody SampleCollectedDTO collectedSample) {
		requireStep(SampleTransitionPolicy.Step.DEPOSIT);
		SimpleDateFormat dateFormat = new SimpleDateFormat("dd/MM/yyyy HH:mm");
		try {
			// get the sample
			Sample sample = sampleService.getOne(collectedSample.getSampleId());
			applyStatus(sample, ESampleStatus.RECEIVED_AT_HUB.name());
			sample.setDeliverAtHubDate(new Date());
			sample.setHubId(collectedSample.getHubId());
			sample.setLabNumber(collectedSample.getLabNumber());
			sample.setLastupdatedAt(new Date());
			sample.setCollectionEndMileage(collectedSample.getCollectionEndMileage());
			sample = sampleService.create(sample);
			collectedSample.setDeliveredAtHubDate(dateFormat.format(new Date()));
			collectedSample.setStatus(ESampleStatus.RECEIVED_AT_HUB.name());

			// create a tracking event
			TrackingEvent trackingEvent = new TrackingEvent();
			trackingEvent.setAppUserId(this.getCurrentUserId());
			trackingEvent.setSampleId(sample.getId());
			trackingEvent.setCreatedAt(new Date());
			trackingEvent.setEventType(TrackingAction.DELIVER_SAMPLE_AT_HUB.name());
			trackingEvent.setMileage(collectedSample.getCollectionEndMileage());
			trackingEvent.setOrgId(collectedSample.getHubId());
			trackingEvent.setOrgType(OrgType.HUB.name());
			eventService.create(trackingEvent);
		} catch (Exception e) {
			log.error("TrackingController operation failed: {}", e.getMessage(), e);
			return new ResponseEntity<>(collectedSample, HttpStatus.INTERNAL_SERVER_ERROR);
		}
		return new ResponseEntity<>(collectedSample, HttpStatus.CREATED);
	}

	@PostMapping("/transfer_sample")
	@SampleWrite
	public ResponseEntity<SampleCollectedDTO> transferSample(@jakarta.validation.Valid @RequestBody SampleCollectedDTO collectedSample) {
		requireStep(SampleTransitionPolicy.Step.TRANSFER);
		try {
			Lab destinationLab = labService.getOne(collectedSample.getDestinationLabId());
			if (ObjectUtils.isEmpty(destinationLab)) {
				destinationLab = new Lab();
			}
			// get the sample
			Sample sample = sampleService.getOne(collectedSample.getSampleId());
			sample.setDestinationLabId(collectedSample.getDestinationLabId());
			sample.setLastupdatedAt(new Date());
			sample.setDestinationLabName(destinationLab.getLabName());
			sample = sampleService.create(sample);
			collectedSample.setDestinationLabName(destinationLab.getLabName());
		} catch (Exception e) {
			log.error("TrackingController operation failed: {}", e.getMessage(), e);
			return new ResponseEntity<>(collectedSample, HttpStatus.INTERNAL_SERVER_ERROR);
		}
		return new ResponseEntity<>(collectedSample, HttpStatus.CREATED);
	}

	@PostMapping("/accept_sample_at_hub")
	@SampleWrite
	public ResponseEntity<SampleCollectedDTO> acceptSampleAtHub(@jakarta.validation.Valid @RequestBody SampleCollectedDTO collectedSample) {
		requireStep(SampleTransitionPolicy.Step.ACCEPTANCE);
		SimpleDateFormat dateFormat = new SimpleDateFormat("dd/MM/yyyy HH:mm");
		try {
			// get the sample
			Sample sample = sampleService.getOne(collectedSample.getSampleId());
			sample.setLabNumber(collectedSample.getLabNumber());
			applyStatus(sample, ESampleStatus.ACCEPTED_AT_HUB.name());
			sample.setAcceptedAtHubDate(dateFormat.parse(collectedSample.getAcceptedAtHubDate()));
			sample.setHubId(collectedSample.getHubId());
			sample.setLastupdatedAt(new Date());
			sample = sampleService.create(sample);
			collectedSample.setStatus(ESampleStatus.ACCEPTED_AT_HUB.name());
			collectedSample.setAcceptedAtHubDate(dateFormat.format(new Date()));
		} catch (Exception e) {
			log.error("TrackingController operation failed: {}", e.getMessage(), e);
			return new ResponseEntity<>(collectedSample, HttpStatus.INTERNAL_SERVER_ERROR);
		}
		return new ResponseEntity<>(collectedSample, HttpStatus.CREATED);
	}

	@PostMapping("/reject_sample")
	@SampleWrite
	public ResponseEntity<SampleCollectedDTO> rejectSample(@jakarta.validation.Valid @RequestBody SampleCollectedDTO collectedSample) {
		requireStep(SampleTransitionPolicy.Step.REJECTION);
		try {
			// get the sample
			Sample sample = sampleService.getOne(collectedSample.getSampleId());
			applyStatus(sample, ESampleStatus.NON_CONFORM.name());
			sample.setRejectionDate(new Date());
			sample.setLastupdatedAt(new Date());
			sample = sampleService.create(sample);
			// create SampleRejection
			SampleRejection rejection = new SampleRejection();
			rejection.setCreatedAt(new Date());
			rejection.setSampleRejectionTypeId(collectedSample.getRejectionTypeId());
			rejection.setSampleId(sample.getId());
			rejection.setComment(collectedSample.getRejectionComment());
			rejection = rejectionService.create(rejection);

		} catch (Exception e) {
			log.error("TrackingController operation failed: {}", e.getMessage(), e);
			return new ResponseEntity<>(collectedSample, HttpStatus.INTERNAL_SERVER_ERROR);
		}
		collectedSample.setStatus(ESampleStatus.NON_CONFORM.name());
		return new ResponseEntity<>(collectedSample, HttpStatus.CREATED);
	}

	@PostMapping("/collect_sample_at_hub")
	@SampleWrite
	public ResponseEntity<SampleCollectedDTO> collectSampleAtHub(@jakarta.validation.Valid @RequestBody SampleCollectedDTO collectedSample) {
		requireStep(SampleTransitionPolicy.Step.COLLECTION);
		try {
			Sample sample = new Sample();
			SimpleDateFormat dateFormat = new SimpleDateFormat("dd/MM/yyyy HH:mm");

			// create a sampleRetrieving
			SampleRetrieving retrieving = new SampleRetrieving();
			retrieving.setSiteId(collectedSample.getSiteId());
			retrieving.setAppUserId(this.getCurrentUserId());
			retrieving.setSampleRetrieveDate(dateFormat.parse(collectedSample.getCollectionDate()));
			retrieving = retrievingService.create(retrieving);
			collectedSample.setSampleRetrievingId(retrieving.getId());

			// get or create a new sample
			if (ObjectUtils.isNotEmpty(collectedSample.getSampleId())) {
				sample = sampleService.getOne(collectedSample.getSampleId());
			}
			if (ObjectUtils.isEmpty(sample)) {
				if (ObjectUtils.isNotEmpty(collectedSample.getSampleIdentifier())) {
					sample = sampleService.findBySampleIdentifier(collectedSample.getSampleIdentifier());
				}
			}
			if (ObjectUtils.isEmpty(sample)) {
				// create a new Sample@
				sample = new Sample();
				SampleType sampleType = sampleTypeService.findByName(collectedSample.getSampleType());
				sample.setSampleTypeId(sampleType.getId());
				sample.setHubId(collectedSample.getHubId());
				sample.setCollectionDate(retrieving.getSampleRetrieveDate());
				sample.setCreatedAt(new Date());
				sample.setPatientIdentifier(collectedSample.getPatientIdentifier());
				sample.setSampleIdentifier(collectedSample.getSampleIdentifier());
				sample.setSampleRetrievingId(retrieving.getId());
				applyStatus(sample, ESampleStatus.ON_TRANSIT.name());
				sample.setLabNumber(collectedSample.getLabNumber());
				sampleService.create(sample);
				collectedSample.setSampleId(sample.getId());
			}
			sample.setLastupdatedAt(new Date());
			collectedSample.setStatus(ESampleStatus.ON_TRANSIT.name());
			sample = sampleService.create(sample);

			// create a tracking event
			TrackingEvent trackingEvent = new TrackingEvent();
			trackingEvent.setSampleId(sample.getId());
			trackingEvent.setAppUserId(this.getCurrentUserId());
			trackingEvent.setCreatedAt(new Date());
			trackingEvent.setEventType(TrackingAction.COLLECT_SAMPLE_AT_HUB.name());
			trackingEvent.setMileage(collectedSample.getCollectionStartMileage());
			trackingEvent.setOrgId(collectedSample.getSiteId());
			trackingEvent.setOrgType(OrgType.HUB.name());
			eventService.create(trackingEvent);

		} catch (Exception e) {
			log.error("TrackingController operation failed: {}", e.getMessage(), e);
			return new ResponseEntity<>(collectedSample, HttpStatus.INTERNAL_SERVER_ERROR);
		}
		return new ResponseEntity<>(collectedSample, HttpStatus.CREATED);
	}

	@PostMapping("/deliver_sample_at_lab")
	@SampleWrite
	public ResponseEntity<SampleCollectedDTO> deliverSampleAtLab(@jakarta.validation.Valid @RequestBody SampleCollectedDTO collectedSample) {
		requireStep(SampleTransitionPolicy.Step.DEPOSIT);
		try {
			// get lab
			Lab lab = labService.getOne(collectedSample.getLabId());
			if (ObjectUtils.isEmpty(lab)) {
				return new ResponseEntity<SampleCollectedDTO>(new SampleCollectedDTO(), HttpStatus.OK);
			}
			String status = ESampleStatus.RECEIVED_AT_REFERENCE_LAB.name();
			if (lab.getLabType().equalsIgnoreCase(LabType.PLATEFORM_LAB.getType())) {
				status = ESampleStatus.RECEIVED_AT_REFERENCE_LAB.name();
			} else if (lab.getLabType().equalsIgnoreCase(LabType.TB_LAB.getType())) {
				status = ESampleStatus.RECEIVED_AT_TB_LAB.name();
			} else if (lab.getLabType().equalsIgnoreCase(LabType.DISTRICT_LAB.getType())) {
				status = ESampleStatus.RECEIVED_AT_DISTRICT_LAB.name();
			}
			// get the sample
			Sample sample = sampleService.getOne(collectedSample.getSampleId());
			// Dépôt figé une fois l'échantillon réceptionné par le laboratoire
			// (même règle que la synchronisation) : le serveur garde sa date et
			// son labo de dépôt ; l'écart est journalisé, sans refus.
			String current = sample.getSampleStatusId() == null ? null
					: sampleStatusService.getOne(sample.getSampleStatusId()).getStatus();
			if (SampleTransitionPolicy.receivedAtLab(current, sample.getAcceptedAtLabDate())) {
				log.info("api/tracker dépôt figé (échantillon {}) : déjà réceptionné ({}), labo demandé {}",
						sample.getId(), current, collectedSample.getLabId());
			} else {
				applyStatus(sample, status);
				sample.setDeliverAtLabDate(new Date());
				sample.setLabId(collectedSample.getLabId());
			}
			sample.setLastupdatedAt(new Date());
			sample.setCollectionEndMileage(collectedSample.getCollectionEndMileage());
			sample = sampleService.create(sample);
			collectedSample.setStatus(status);

			// create a tracking event
			TrackingEvent trackingEvent = new TrackingEvent();
			trackingEvent.setSampleId(sample.getId());
			trackingEvent.setAppUserId(this.getCurrentUserId());
			trackingEvent.setCreatedAt(new Date());
			trackingEvent.setEventType(TrackingAction.DELIVER_SAMPLE_AT_LAB.name());
			trackingEvent.setMileage(collectedSample.getCollectionEndMileage());
			trackingEvent.setOrgId(collectedSample.getLabId());
			trackingEvent.setOrgType(OrgType.LAB.name());
			eventService.create(trackingEvent);
		} catch (Exception e) {
			log.error("TrackingController operation failed: {}", e.getMessage(), e);
			return new ResponseEntity<>(collectedSample, HttpStatus.INTERNAL_SERVER_ERROR);
		}
		return new ResponseEntity<>(collectedSample, HttpStatus.CREATED);
	}

	@PostMapping("/accept_sample_at_lab")
	@SampleWrite
	public ResponseEntity<SampleCollectedDTO> acceptSampleAtLab(@jakarta.validation.Valid @RequestBody SampleCollectedDTO collectedSample) {
		requireStep(SampleTransitionPolicy.Step.ACCEPTANCE);
		SimpleDateFormat dateFormat = new SimpleDateFormat("dd/MM/yyyy HH:mm");
		try {
			// get lab status
			Lab lab = labService.getOne(collectedSample.getLabId());
			if (ObjectUtils.isEmpty(lab)) {
				return new ResponseEntity<SampleCollectedDTO>(new SampleCollectedDTO(), HttpStatus.OK);
			}
			String status = ESampleStatus.ACCEPTED_AT_REFERENCE_LAB.name();
			if (lab.getLabType().equalsIgnoreCase(LabType.PLATEFORM_LAB.getType())) {
				status = ESampleStatus.ACCEPTED_AT_REFERENCE_LAB.name();
			} else if (lab.getLabType().equalsIgnoreCase(LabType.TB_LAB.getType())) {
				status = ESampleStatus.ACCEPTED_AT_TB_LAB.name();
			} else if (lab.getLabType().equalsIgnoreCase(LabType.DISTRICT_LAB.getType())) {
				status = ESampleStatus.ACCEPTED_AT_DISTRICT_LAB.name();
			}
			// get the sample
			Sample sample = sampleService.getOne(collectedSample.getSampleId());
			applyStatus(sample, status);
			sample.setAcceptedAtLabDate(new Date());
			sample.setLabNumber(collectedSample.getLabNumber());
			sample.setLabId(collectedSample.getLabId());
			sample.setLastupdatedAt(new Date());
			sample = sampleService.create(sample);
			collectedSample.setAcceptedAtReferenceLabDate(dateFormat.format(new Date()));
			collectedSample.setStatus(status);
		} catch (Exception e) {
			log.error("TrackingController operation failed: {}", e.getMessage(), e);
			return new ResponseEntity<>(collectedSample, HttpStatus.INTERNAL_SERVER_ERROR);
		}
		return new ResponseEntity<>(collectedSample, HttpStatus.CREATED);
	}

	@PostMapping("/collect_result")
	@SampleWrite
	public ResponseEntity<SampleCollectedDTO> collectResult(@jakarta.validation.Valid @RequestBody SampleCollectedDTO collectedSample) {
		requireStep(SampleTransitionPolicy.Step.RESULT_COLLECTION);
		SimpleDateFormat dateFormat = new SimpleDateFormat("dd/MM/yyyy HH:mm");
		try {
			// get the sample
			Sample sample = sampleService.getOne(collectedSample.getSampleId());
			applyStatus(sample, ESampleStatus.RESULT_COLLECTED.name());
			sample.setResultCollectionDate(new Date());
			sample.setLastupdatedAt(new Date());
			sample.setResultStartMileage(collectedSample.getResultStartMileage());
			sample = sampleService.create(sample);
			collectedSample.setResultCollectionDate(dateFormat.format(new Date()));

			// create a tracking event
			TrackingEvent trackingEvent = new TrackingEvent();
			trackingEvent.setSampleId(sample.getId());
			trackingEvent.setAppUserId(this.getCurrentUserId());
			trackingEvent.setCreatedAt(new Date());
			trackingEvent.setEventType(TrackingAction.COLLECT_RESULT_AT_LAB.name());
			trackingEvent.setMileage(collectedSample.getResultStartMileage());
			trackingEvent.setOrgId(collectedSample.getLabId());
			trackingEvent.setOrgType(OrgType.LAB.name());
			eventService.create(trackingEvent);

		} catch (Exception e) {
			log.error("TrackingController operation failed: {}", e.getMessage(), e);
			return new ResponseEntity<>(collectedSample, HttpStatus.INTERNAL_SERVER_ERROR);
		}
		return new ResponseEntity<>(collectedSample, HttpStatus.CREATED);
	}

	@PostMapping("/deliver_result")
	@SampleWrite
	public ResponseEntity<SampleCollectedDTO> deliverResult(@jakarta.validation.Valid @RequestBody SampleCollectedDTO collectedSample) {
		requireStep(SampleTransitionPolicy.Step.RESULT_DELIVERY);
		SimpleDateFormat dateFormat = new SimpleDateFormat("dd/MM/yyyy HH:mm");
		try {
			// get the sample
			Sample sample = sampleService.getOne(collectedSample.getSampleId());
			applyStatus(sample, ESampleStatus.RESULT_ON_SITE.name());
			sample.setResultEndMileage(collectedSample.getResultEndMileage());
			sample.setResultDeliveryDate(new Date());
			sample.setLastupdatedAt(new Date());
			sample = sampleService.create(sample);

			collectedSample.setResultDeliveryDate(dateFormat.format(new Date()));
			collectedSample.setStatus(ESampleStatus.RESULT_ON_SITE.name());

			// create a tracking event
			TrackingEvent trackingEvent = new TrackingEvent();
			trackingEvent.setSampleId(sample.getId());
			trackingEvent.setAppUserId(this.getCurrentUserId());
			trackingEvent.setCreatedAt(new Date());
			trackingEvent.setEventType(TrackingAction.DELIVER_RESULT_AT_FACILITY.name());
			trackingEvent.setMileage(collectedSample.getResultEndMileage());
			trackingEvent.setOrgId(collectedSample.getLabId());
			trackingEvent.setOrgType(OrgType.SITE.name());
			eventService.create(trackingEvent);
		} catch (Exception e) {
			log.error("TrackingController operation failed: {}", e.getMessage(), e);
			return new ResponseEntity<>(collectedSample, HttpStatus.INTERNAL_SERVER_ERROR);
		}
		return new ResponseEntity<>(collectedSample, HttpStatus.CREATED);
	}

	@PostMapping("/analysis_done")
	@SampleWrite
	public ResponseEntity<SampleCollectedDTO> analysisDone(@jakarta.validation.Valid @RequestBody SampleCollectedDTO collectedSample) {
		requireStep(SampleTransitionPolicy.Step.ANALYSIS_DONE);
		SimpleDateFormat dateFormat = new SimpleDateFormat("dd/MM/yyyy HH:mm");
		try {
			// get the sample
			Sample sample = sampleService.getOne(collectedSample.getSampleId());
			applyStatus(sample, ESampleStatus.ANALYSIS_DONE.name());
			sample.setAnalysisCompletedDate(dateFormat.parse(collectedSample.getAnalysisCompletedDate()));
			sample.setAnalysisReleasedDate(dateFormat.parse(collectedSample.getAnalysisReleasedDate()));
			sample.setResultReportedDate(new Date());
			sample.setLastupdatedAt(new Date());
			sample = sampleService.create(sample);

			collectedSample.setAnalysisResultReportedDate(dateFormat.format(sample.getResultReportedDate()));
			collectedSample.setStatus(ESampleStatus.ANALYSIS_DONE.name());
		} catch (Exception e) {
			log.error("TrackingController operation failed: {}", e.getMessage(), e);
			return new ResponseEntity<>(collectedSample, HttpStatus.INTERNAL_SERVER_ERROR);
		}
		return new ResponseEntity<>(collectedSample, HttpStatus.CREATED);
	}

	@PostMapping("/analysis_failed")
	@SampleWrite
	public ResponseEntity<SampleCollectedDTO> analysisFailed(@jakarta.validation.Valid @RequestBody SampleCollectedDTO collectedSample) {
		requireStep(SampleTransitionPolicy.Step.ANALYSIS_FAILED);
		SimpleDateFormat dateFormat = new SimpleDateFormat("dd/MM/yyyy HH:mm");
		try {
			// get the sample
			Sample sample = sampleService.getOne(collectedSample.getSampleId());
			applyStatus(sample, ESampleStatus.ANALYSIS_FAILED.name());
			sample.setAnalysisCompletedDate(dateFormat.parse(collectedSample.getAnalysisCompletedDate()));
			sample.setLastupdatedAt(new Date());
			sample = sampleService.create(sample);

			collectedSample.setStatus(ESampleStatus.ANALYSIS_FAILED.name());
		} catch (Exception e) {
			log.error("TrackingController operation failed: {}", e.getMessage(), e);
			return new ResponseEntity<>(collectedSample, HttpStatus.INTERNAL_SERVER_ERROR);
		}
		return new ResponseEntity<>(collectedSample, HttpStatus.CREATED);
	}

	@PostMapping(value = "delete_sample/{sampleId}", produces = "application/json")
	@SampleWrite
	public ResponseEntity<Boolean> deleteSample(@PathVariable Integer sampleId) {
		requireStep(SampleTransitionPolicy.Step.COLLECTION);
		Sample sampleToDelete = sampleService.getOne(sampleId);
		if (ObjectUtils.isNotEmpty(sampleToDelete)) {
			SampleStatus sampleStatus = sampleStatusService.findByStatus(ESampleStatus.ON_TRANSIT.name());
			if (sampleToDelete.getSampleStatusId().equals(sampleStatus.getId())) {
				Boolean result = sampleService.delete(sampleId);
				return new ResponseEntity<Boolean>(result, HttpStatus.OK);
			}
		}
		return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
	}

	@GetMapping(value = "sample_in_transit", produces = "application/json")
	public ResponseEntity<List<Map<String, Object>>> getSampleInTransit() {
		List<Map<String, Object>> sampleList = sampleService.getSampleInTransitForUser(this.getCurrentUserId());
		return new ResponseEntity<List<Map<String, Object>>>(sampleList, HttpStatus.OK);
	}

	@GetMapping(value = "result_for_site/{siteId}", produces = "application/json")
	public ResponseEntity<List<Map<String, Object>>> getSampleResultForSite(@PathVariable Integer siteId) {
		List<Map<String, Object>> sampleList = sampleService.getSampleResultForUserAndSite(this.getCurrentUserId(),
				siteId);
		return new ResponseEntity<List<Map<String, Object>>>(sampleList, HttpStatus.OK);
	}

	@GetMapping(value = "sample_in_transit/lab/{labId}", produces = "application/json")
	public ResponseEntity<List<Map<String, Object>>> getSampleInTransitForLab(@PathVariable Integer labId) {
		List<Map<String, Object>> sampleList = new ArrayList<Map<String, Object>>();
		Lab theLab = labService.getOne(labId);
		List<String> plateformeSampleTypes = Arrays.asList("CV", "EID", "BI", "BS", "HPV");
		List<String> districtSampleTypes = Arrays.asList("BI", "BS");
		List<String> catSampleTypes = Arrays.asList("HPV", "TB");
		List<String> hubSampleTypes = Arrays.asList("CV", "EID", "BI", "BS", "HPV", "TB");
		if (ObjectUtils.isNotEmpty(theLab)) {
			if (theLab.getLabType().equalsIgnoreCase(LabType.PLATEFORM_LAB.getType())) {
				sampleList = sampleService.getSampleInTransitForUserAndLab(this.getCurrentUserId(), labId,
						plateformeSampleTypes);
			} else if (theLab.getLabType().equalsIgnoreCase(LabType.HUB_LAB.getType())) {
				sampleList = sampleService.getSampleInTransitForUserAndLab(this.getCurrentUserId(), labId,
						hubSampleTypes);
			} else if (theLab.getLabType().equalsIgnoreCase(LabType.DISTRICT_LAB.getType())) {
				sampleList = sampleService.getSampleInTransitForUserAndLab(this.getCurrentUserId(), labId,
						districtSampleTypes);
			} else if (theLab.getLabType().equalsIgnoreCase(LabType.TB_LAB.getType())) {
				sampleList = sampleService.getSampleInTransitForUserAndLab(this.getCurrentUserId(), labId,
						catSampleTypes);
			} else {
				sampleList = sampleService.getSampleInTransitForUserAndLab(this.getCurrentUserId(), labId);
			}
		}

		return new ResponseEntity<List<Map<String, Object>>>(sampleList, HttpStatus.OK);
	}

	@GetMapping(value = "sample_at_hub/{hubId}", produces = "application/json")
	public ResponseEntity<List<Map<String, Object>>> getSampleAtHub(@PathVariable Integer hubId) {
		List<Map<String, Object>> sampleList = sampleService.getSampleAtHubForAcceptance(hubId);
		return new ResponseEntity<List<Map<String, Object>>>(sampleList, HttpStatus.OK);
	}

	@GetMapping(value = "sample_at_hub_accepted/{hubId}", produces = "application/json")
	public ResponseEntity<List<Map<String, Object>>> getSampleAtHubAccepted(@PathVariable Integer hubId) {
		List<Map<String, Object>> sampleList = sampleService.getAcceptedSampleAtHub(hubId);
		return new ResponseEntity<List<Map<String, Object>>>(sampleList, HttpStatus.OK);
	}

	@GetMapping(value = "sample_at_lab/{labId}", produces = "application/json")
	public ResponseEntity<List<Map<String, Object>>> getSampleAtLab(@PathVariable Integer labId) {
		// get lab status
		Lab lab = labService.getOne(labId);
		if (ObjectUtils.isEmpty(lab)) {
			return new ResponseEntity<List<Map<String, Object>>>(new ArrayList<Map<String, Object>>(), HttpStatus.OK);
		}
		String status = ESampleStatus.RECEIVED_AT_REFERENCE_LAB.name();
		if (lab.getLabType().equalsIgnoreCase(LabType.PLATEFORM_LAB.getType())) {
			status = ESampleStatus.RECEIVED_AT_REFERENCE_LAB.name();
		} else if (lab.getLabType().equalsIgnoreCase(LabType.TB_LAB.getType())) {
			status = ESampleStatus.RECEIVED_AT_TB_LAB.name();
		} else if (lab.getLabType().equalsIgnoreCase(LabType.DISTRICT_LAB.getType())) {
			status = ESampleStatus.RECEIVED_AT_DISTRICT_LAB.name();
		}
		List<Map<String, Object>> sampleList = sampleService.getSampleAtLabForAcceptance(labId, status);
		return new ResponseEntity<List<Map<String, Object>>>(sampleList, HttpStatus.OK);
	}

	@GetMapping(value = "sample_at_lab_accepted/{labId}", produces = "application/json")
	public ResponseEntity<List<Map<String, Object>>> getSampleAtLabAccepted(@PathVariable Integer labId) {

		Lab lab = labService.getOne(labId);
		if (ObjectUtils.isEmpty(lab)) {
			return new ResponseEntity<List<Map<String, Object>>>(new ArrayList<Map<String, Object>>(), HttpStatus.OK);
		}
		String status = ESampleStatus.ACCEPTED_AT_REFERENCE_LAB.name();
		if (lab.getLabType().equalsIgnoreCase(LabType.PLATEFORM_LAB.getType())) {
			status = ESampleStatus.ACCEPTED_AT_REFERENCE_LAB.name();
		} else if (lab.getLabType().equalsIgnoreCase(LabType.TB_LAB.getType())) {
			status = ESampleStatus.ACCEPTED_AT_TB_LAB.name();
		} else if (lab.getLabType().equalsIgnoreCase(LabType.DISTRICT_LAB.getType())) {
			status = ESampleStatus.ACCEPTED_AT_DISTRICT_LAB.name();
		}

		List<Map<String, Object>> sampleList = sampleService.getAcceptedSampleAtLab(labId, status);
		return new ResponseEntity<List<Map<String, Object>>>(sampleList, HttpStatus.OK);
	}

	@GetMapping(value = "analysis_done_at_lab/{labId}", produces = "application/json")
	public ResponseEntity<List<Map<String, Object>>> getAnalysisDoneAtLab(@PathVariable Integer labId) {
		List<Map<String, Object>> sampleList = sampleService.getAnalysisDoneAtLab(labId);
		return new ResponseEntity<List<Map<String, Object>>>(sampleList, HttpStatus.OK);
	}

	@GetMapping(value = "analysis_rejected_at_lab/{labId}", produces = "application/json")
	public ResponseEntity<List<Map<String, Object>>> getAnalysisRejectedAtLab(@PathVariable Integer labId) {
		List<Map<String, Object>> sampleList = sampleService.getAnalysisFailedAtLab(labId);
		return new ResponseEntity<List<Map<String, Object>>>(sampleList, HttpStatus.OK);
	}

	@GetMapping(value = "sample_count_by_status", produces = "application/json")
	public ResponseEntity<Map<String, Object>> getSampleByStatus() {
		Map<String, Object> sampleCount = sampleService.getSampleCountByStatus();
		return new ResponseEntity<Map<String, Object>>(sampleCount, HttpStatus.OK);
	}


	/**
	 * Étape permise au profil du compte connecté (rôle ou type), sinon refus
	 * explicite (403) et journalisé, cf. SampleTransitionPolicy.
	 */
	private void requireStep(SampleTransitionPolicy.Step step) {
		AppUser user = accountService.findUserById(this.getCurrentUserId()).orElse(null);
		SampleTransitionPolicy.Profile profile = SampleTransitionPolicy.profileOf(user);
		SampleTransitionPolicy.refusal(profile, null, java.util.EnumSet.of(step)).ifPresent(message -> {
			log.warn("api/tracker refusé (user={}, profil={}, étape={}) : {}",
					user != null ? user.getLogin() : null, profile, step, message);
			throw new TransitionNotAllowedException(message);
		});
	}

	/**
	 * Statut posé par un point d'accès, sauf s'il ramenait l'échantillon à une
	 * étape antérieure à celle du serveur : il est alors gardé, et l'écart
	 * journalisé (même règle que la synchronisation).
	 */
	private void applyStatus(Sample sample, String target) {
		String current = null;
		if (sample.getSampleStatusId() != null) {
			org.itech.labSampleTracker.entities.SampleStatus st = sampleStatusService.getOne(sample.getSampleStatusId());
			current = st != null ? st.getStatus() : null;
		}
		if (SampleTransitionPolicy.goesBack(current, target)) {
			log.info("api/tracker recul ignoré (échantillon {}) : statut serveur {}, statut demandé {}",
					sample.getId(), current, target);
			return;
		}
		sample.setSampleStatusId(sampleStatusService.findByStatus(target).getId());
	}
}
