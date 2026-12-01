package org.itech.labSampleTracker.controller;

import org.itech.labSampleTracker.entities.SampleNature;
import org.itech.labSampleTracker.security.AdminRead;
import org.itech.labSampleTracker.security.AdminWrite;
import org.itech.labSampleTracker.service.SampleNatureService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Administration des natures du prélèvement. Une nature se désactive, elle ne
 * se supprime pas : les échantillons déjà saisis la gardent.
 */
@Controller
@RequestMapping("/samplenature")
public class SampleNatureController extends BaseController {

	@Autowired
	private SampleNatureService natureService;

	@GetMapping(value = "")
	@AdminRead
	public String list(Model model) {
		model.addAttribute("natures", natureService.findAllOrdered());
		model.addAttribute("unrecognized", natureService.findUnrecognized());
		return "samplenature/index";
	}

	@GetMapping(value = "/new")
	@AdminWrite
	public String newForm(Model model) {
		if (!model.containsAttribute("nature")) {
			SampleNature n = new SampleNature();
			n.setDisplayOrder(natureService.findAllOrdered().size() + 1);
			model.addAttribute("nature", n);
		}
		return "samplenature/form";
	}

	@PostMapping(value = "/new")
	@AdminWrite
	public String create(@RequestParam(required = false) String code, @RequestParam(required = false) String label,
			@RequestParam(required = false) Integer displayOrder,
			@RequestParam(required = false, defaultValue = "false") boolean isActive,
			RedirectAttributes redirect) {
		try {
			SampleNature saved = natureService.save(null, code, label, displayOrder, isActive);
			redirect.addFlashAttribute("message_success", "Nature « " + saved.getLabel() + " » ajoutée.");
			return "redirect:/samplenature";
		} catch (IllegalArgumentException ex) {
			redirect.addFlashAttribute("message_error", ex.getMessage());
			redirect.addFlashAttribute("nature", entered(null, code, label, displayOrder, isActive));
			return "redirect:/samplenature/new";
		}
	}

	@GetMapping(value = "/update/{id}")
	@AdminWrite
	public String editForm(@PathVariable Integer id, Model model, RedirectAttributes redirect) {
		if (!model.containsAttribute("nature")) {
			SampleNature n = natureService.getOne(id);
			if (n == null) {
				redirect.addFlashAttribute("message_error", "Nature du prélèvement introuvable.");
				return "redirect:/samplenature";
			}
			model.addAttribute("nature", n);
		}
		model.addAttribute("sample_count", natureService.countSamples(id));
		return "samplenature/form";
	}

	@PostMapping(value = "/update/{id}")
	@AdminWrite
	public String update(@PathVariable Integer id, @RequestParam(required = false) String code,
			@RequestParam(required = false) String label, @RequestParam(required = false) Integer displayOrder,
			@RequestParam(required = false, defaultValue = "false") boolean isActive,
			RedirectAttributes redirect) {
		try {
			natureService.save(id, code, label, displayOrder, isActive);
			redirect.addFlashAttribute("message_success", "Modification enregistrée.");
			return "redirect:/samplenature";
		} catch (IllegalArgumentException ex) {
			redirect.addFlashAttribute("message_error", ex.getMessage());
			redirect.addFlashAttribute("nature", entered(id, code, label, displayOrder, isActive));
			return "redirect:/samplenature/update/" + id;
		}
	}

	@PostMapping(value = "/{id}/deactivate")
	@AdminWrite
	public String deactivate(@PathVariable Integer id, RedirectAttributes redirect) {
		return setActive(id, false, redirect);
	}

	@PostMapping(value = "/{id}/activate")
	@AdminWrite
	public String activate(@PathVariable Integer id, RedirectAttributes redirect) {
		return setActive(id, true, redirect);
	}

	private String setActive(Integer id, boolean active, RedirectAttributes redirect) {
		try {
			natureService.setActive(id, active);
			redirect.addFlashAttribute("message_success", active
					? "Nature réactivée : elle est de nouveau proposée à la saisie."
					: "Nature désactivée : elle n'est plus proposée à la saisie, les échantillons la gardent.");
		} catch (IllegalArgumentException ex) {
			redirect.addFlashAttribute("message_error", ex.getMessage());
		}
		return "redirect:/samplenature";
	}

	private static SampleNature entered(Integer id, String code, String label, Integer order, boolean active) {
		SampleNature n = new SampleNature();
		n.setId(id);
		n.setCode(code);
		n.setLabel(label);
		n.setDisplayOrder(order);
		n.setIsActive(active);
		return n;
	}
}
