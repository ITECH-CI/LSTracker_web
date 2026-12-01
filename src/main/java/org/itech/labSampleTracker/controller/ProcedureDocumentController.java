package org.itech.labSampleTracker.controller;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Date;

import org.itech.labSampleTracker.dao.ProcedureDocumentRepository;
import org.itech.labSampleTracker.entities.ProcedureDocument;
import org.itech.labSampleTracker.security.AdminRead;
import org.itech.labSampleTracker.security.AdminWrite;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import jakarta.servlet.http.HttpServletResponse;

/**
 * Manuels de procédure : plusieurs documents PDF, consultables par tous les
 * utilisateurs connectés depuis Aide › Manuels de procédure, publiés et tenus
 * à jour par les administrateurs nationaux depuis la page des manuels d'aide.
 */
@Controller
public class ProcedureDocumentController extends BaseController {

	private static final Logger log = LoggerFactory.getLogger(ProcedureDocumentController.class);

	static final int TITLE_MAX = 200;
	static final int DESCRIPTION_MAX = 1000;

	private final ProcedureDocumentRepository repository;

	public ProcedureDocumentController(ProcedureDocumentRepository repository) {
		this.repository = repository;
	}

	// --- Consultation (menu Aide) -------------------------------------------

	/** Liste des manuels de procédure actifs, dans l'ordre d'affichage. */
	@GetMapping("/aide/procedures")
	public String list(Model model) {
		model.addAttribute("documents", repository.findActiveInfo());
		return "helpdocument/procedures";
	}

	/** Ancienne adresse du manuel de procédure unique (favoris, liens). */
	@GetMapping("/aide/manuel-procedure")
	public String legacy() {
		return "redirect:/aide/procedures";
	}

	/** Un manuel actif ; un manuel inactif ou inconnu est introuvable. */
	@GetMapping("/aide/procedures/{id}")
	@Transactional(readOnly = true)
	public ModelAndView show(@PathVariable Integer id, HttpServletResponse response) throws IOException {
		ProcedureDocument doc = repository.findById(id).filter(d -> Boolean.TRUE.equals(d.getIsActive())).orElse(null);
		return serve(doc, response);
	}

	// --- Administration ------------------------------------------------------

	/** Aperçu par l'administration, actif ou non. */
	@GetMapping("/manuels/procedures/{id}/fichier")
	@AdminRead
	@Transactional(readOnly = true)
	public ModelAndView preview(@PathVariable Integer id, HttpServletResponse response) throws IOException {
		return serve(repository.findById(id).orElse(null), response);
	}

	@PostMapping("/manuels/procedures")
	@AdminWrite
	public String create(@RequestParam String title, @RequestParam(required = false) String description,
			@RequestParam(name = "displayOrder", defaultValue = "0") Integer displayOrder,
			@RequestParam(name = "active", defaultValue = "false") boolean active,
			@RequestParam("file") MultipartFile file, RedirectAttributes redirect) {
		String error = validateMetadata(title, description);
		if (error == null) {
			error = HelpDocumentController.validatePdf(file);
		}
		if (error != null) {
			redirect.addFlashAttribute("message_error", error);
			return "redirect:/manuels";
		}
		ProcedureDocument doc = new ProcedureDocument();
		apply(doc, title, description, displayOrder, active);
		if (!attach(doc, file, redirect)) {
			return "redirect:/manuels";
		}
		repository.save(doc);
		log.info("Manuel de procédure « {} » publié par {}", doc.getTitle(), getUsername());
		redirect.addFlashAttribute("message_success", "« " + doc.getTitle() + " » publié"
				+ (active ? ". Il est disponible dans le menu Aide." : ", inactif : il n'est pas encore proposé dans le menu Aide."));
		return "redirect:/manuels";
	}

	/** Modifie titre, description, ordre et état ; un nouveau fichier remplace le précédent. */
	@PostMapping("/manuels/procedures/{id}")
	@AdminWrite
	public String update(@PathVariable Integer id, @RequestParam String title,
			@RequestParam(required = false) String description,
			@RequestParam(name = "displayOrder", defaultValue = "0") Integer displayOrder,
			@RequestParam(name = "active", defaultValue = "false") boolean active,
			@RequestParam(name = "file", required = false) MultipartFile file, RedirectAttributes redirect) {
		ProcedureDocument doc = repository.findById(id).orElse(null);
		if (doc == null) {
			redirect.addFlashAttribute("message_error", "Manuel de procédure introuvable.");
			return "redirect:/manuels";
		}
		String error = validateMetadata(title, description);
		boolean newFile = file != null && !file.isEmpty();
		if (error == null && newFile) {
			error = HelpDocumentController.validatePdf(file);
		}
		if (error != null) {
			redirect.addFlashAttribute("message_error", error);
			return "redirect:/manuels";
		}
		apply(doc, title, description, displayOrder, active);
		if (newFile && !attach(doc, file, redirect)) {
			return "redirect:/manuels";
		}
		repository.save(doc);
		log.info("Manuel de procédure « {} » modifié par {}", doc.getTitle(), getUsername());
		redirect.addFlashAttribute("message_success", "« " + doc.getTitle() + " » enregistré.");
		return "redirect:/manuels";
	}

	@PostMapping("/manuels/procedures/{id}/delete")
	@AdminWrite
	public String delete(@PathVariable Integer id, RedirectAttributes redirect) {
		repository.findById(id).ifPresent(doc -> {
			repository.delete(doc);
			log.info("Manuel de procédure « {} » supprimé par {}", doc.getTitle(), getUsername());
			redirect.addFlashAttribute("message_success", "« " + doc.getTitle() + " » supprimé.");
		});
		return "redirect:/manuels";
	}

	// --- Règles ----------------------------------------------------------------

	/** Titre obligatoire (200 caractères au plus), description de 1 000 caractères au plus. */
	static String validateMetadata(String title, String description) {
		if (title == null || title.isBlank()) {
			return "Le titre est obligatoire.";
		}
		if (title.trim().length() > TITLE_MAX) {
			return "Titre trop long (" + TITLE_MAX + " caractères au maximum).";
		}
		if (description != null && description.trim().length() > DESCRIPTION_MAX) {
			return "Description trop longue (" + DESCRIPTION_MAX + " caractères au maximum).";
		}
		return null;
	}

	private void apply(ProcedureDocument doc, String title, String description, Integer displayOrder,
			boolean active) {
		doc.setTitle(title.trim());
		doc.setDescription(description == null || description.isBlank() ? null : description.trim());
		doc.setDisplayOrder(displayOrder == null ? 0 : displayOrder);
		doc.setIsActive(active);
	}

	private boolean attach(ProcedureDocument doc, MultipartFile file, RedirectAttributes redirect) {
		try {
			doc.setContent(file.getBytes());
		} catch (IOException e) {
			redirect.addFlashAttribute("message_error", "Lecture du fichier impossible : " + e.getMessage());
			return false;
		}
		doc.setFileName(safeFileName(file.getOriginalFilename()));
		doc.setContentType(MediaType.APPLICATION_PDF_VALUE);
		doc.setSizeBytes(file.getSize());
		doc.setUploadedAt(new Date());
		doc.setUploadedBy(getUsername());
		return true;
	}

	/** Nom de fichier conservé pour l'affichage, sans chemin ni caractère de contrôle. */
	static String safeFileName(String original) {
		String name = original == null ? "" : original.replaceAll(".*[/\\\\]", "").replaceAll("[\\p{Cntrl}\"]", "").trim();
		if (name.isEmpty()) {
			name = "manuel-de-procedure.pdf";
		}
		return name.length() > 200 ? name.substring(0, 200) : name;
	}

	private static ModelAndView serve(ProcedureDocument doc, HttpServletResponse response) throws IOException {
		if (doc == null) {
			ModelAndView notFound = new ModelAndView("error/404");
			notFound.setStatus(HttpStatus.NOT_FOUND);
			return notFound;
		}
		response.setContentType(MediaType.APPLICATION_PDF_VALUE);
		response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
				ContentDisposition.inline().filename(doc.getFileName(), StandardCharsets.UTF_8).build().toString());
		response.setHeader(HttpHeaders.CACHE_CONTROL, "no-cache");
		response.setContentLengthLong(doc.getContent().length);
		response.getOutputStream().write(doc.getContent());
		return null; // réponse déjà écrite
	}
}
