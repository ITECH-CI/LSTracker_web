/* 
 * Created on 2024-03-31 ( Date ISO 2024-03-31 - Time 19:08:03 )
 */
package org.itech.labSampleTracker.controller;

import org.itech.labSampleTracker.security.AdminRead;
import org.itech.labSampleTracker.security.AdminWrite;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.StringUtils;
import org.itech.labSampleTracker.dto.ProfileDTO;
import org.itech.labSampleTracker.dto.UserDTO;
import org.itech.labSampleTracker.dto.UserOrgDTO;
import org.itech.labSampleTracker.entities.AppUser;
import org.itech.labSampleTracker.entities.AppUserHasCircuit;
import org.itech.labSampleTracker.entities.AppUserHasDistrict;
import org.itech.labSampleTracker.entities.AppUserHasLab;
import org.itech.labSampleTracker.entities.AppUserHasRegion;
import org.itech.labSampleTracker.entities.AppUserHasSite;
import org.itech.labSampleTracker.enums.UserLevel;
import org.itech.labSampleTracker.enums.UserRole;
import org.itech.labSampleTracker.enums.UserType;
import org.itech.labSampleTracker.exception.OperationFailedException;
import org.itech.labSampleTracker.exception.ResourceNotFoundException;
import org.itech.labSampleTracker.service.AppUserService;
import org.itech.labSampleTracker.service.CircuitService;
import org.itech.labSampleTracker.service.DistrictService;
import org.itech.labSampleTracker.service.LabService;
import org.itech.labSampleTracker.service.RegionService;
import org.itech.labSampleTracker.service.SiteService;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.itech.labSampleTracker.dto.ChangePasswordDTO;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;

import jakarta.validation.Valid;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * <h2>AppUserController</h2>
 */
@Controller
@RequestMapping("/appuser")
@AdminWrite
@lombok.extern.slf4j.Slf4j
public class AppUserController extends BaseController {

	@Autowired
	private AppUserService appuserService;

	@Autowired
	private RegionService regionService;

	@Autowired
	private DistrictService districtService;

	@Autowired
	private SiteService siteService;

	@Autowired
	private LabService labService;
	
	@Autowired
	private CircuitService circuitService;

	@Autowired
	private org.itech.labSampleTracker.service.security.UserSessionManagementService userSessionManagementService;

	@Autowired
	private org.itech.labSampleTracker.security.LoginAttemptListener loginAttempts;

	@Autowired
	private org.itech.labSampleTracker.service.security.UserScopeService userScopeService;

	@Autowired
	private org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder bCryptPasswordEncoder;

	private AppUser appUser;

	/**
	 * Superviseur régional ou de district : le niveau d'organisation suit le
	 * rôle (région ou district) et le type est « AUTRE », pour qu'aucun
	 * traitement fondé sur le type (convoyeur, biologiste, administrateur) ne
	 * lui ouvre plus que la consultation de ses zones. Au moins une zone doit
	 * être affectée.
	 *
	 * @return le message d'erreur, ou null si le formulaire est recevable
	 */
	static String applySupervisorRules(UserDTO dto) {
		UserRole role = dto.getRole();
		if (role == null || !role.isZoneSupervisor()) {
			return null;
		}
		dto.setUserLevel(role.getRequiredLevel());
		dto.setUserType(UserType.OTHER);
		if (supervisorZones(dto).isEmpty()) {
			return role == UserRole.SUPERVISEUR_REGION
					? "Un superviseur régional doit être affecté à au moins une région."
					: "Un superviseur de district doit être affecté à au moins un district.";
		}
		return null;
	}

	/** Zones saisies pour un superviseur : ses régions ou ses districts selon le rôle. */
	static List<Integer> supervisorZones(UserDTO dto) {
		List<Integer> zones = dto.getRole() == UserRole.SUPERVISEUR_REGION ? dto.getRegions() : dto.getDistricts();
		return zones == null ? List.of() : zones.stream().filter(Objects::nonNull).distinct().toList();
	}

	/**
	 * Le rôle Administrateur système ne s'attribue ni ne se retire que par un
	 * administrateur système.
	 *
	 * @return le message d'erreur, ou null si le changement est permis
	 */
	static String superAdminRuleError(boolean currentIsSuperAdmin, String previousRole, UserRole requested) {
		if (currentIsSuperAdmin || requested == null) {
			return null;
		}
		String superAdmin = UserRole.SUPER_ADMIN.getRole();
		boolean grants = requested == UserRole.SUPER_ADMIN && !superAdmin.equals(previousRole);
		boolean revokes = superAdmin.equals(previousRole) && requested != UserRole.SUPER_ADMIN;
		return grants || revokes ? "Seul un administrateur système peut attribuer ou retirer ce rôle." : null;
	}

	/** Verrouillage par un administrateur : date et cause ; déverrouillage : effacées. */
	private static void recordLock(AppUser u, boolean locked) {
		u.setLockedAt(locked ? new java.util.Date() : null);
		u.setLockReason(locked ? org.itech.labSampleTracker.enums.UserStatus.LOCKED_BY_ADMIN : null);
	}

	/** Statut affiché sur la fiche (même règle que la liste). */
	private static void addStatus(Model model, AppUser u) {
		org.itech.labSampleTracker.enums.UserStatus st = org.itech.labSampleTracker.enums.UserStatus
				.of(u.getIsActive(), u.getIsLocked(), u.getPasswordReset());
		model.addAttribute("userStatus", st);
		model.addAttribute("userStatusTooltip", st.tooltip(u.getLockReason(), u.getLockedAt()));
	}

	private boolean currentIsSuperAdmin() {
		return this.getUserRoles().contains("ROLE_SUPER_ADMIN");
	}

	/** Listes du formulaire de compte ; editedRole : rôle actuel du compte modifié, null à la création. */
	private void prepareUserForm(Model model, String editedRole) {
		model.addAttribute("userTypes", UserType.values());
		model.addAttribute("userRoles", UserRole.assignable(currentIsSuperAdmin(), editedRole));
		model.addAttribute("userLevels", UserLevel.values());
		model.addAttribute("loginRule", org.itech.labSampleTracker.dto.LoginRule.MESSAGE);
		model.addAttribute("regions", regionService.getRegionIdAndName());
		model.addAttribute("districts", districtService.getDistrictIdAndNames());
	}

	@PostMapping(value = "/new")
	public String createAppUser(@Valid UserDTO userDTO, BindingResult result, Model model) {
		prepareUserForm(model, null);
		if (result.hasErrors()) {
			// Message de chaque champ, sous le champ et en résumé en tête.
			model.addAttribute("form_errors", org.itech.labSampleTracker.helper.FormErrors.messages(result));
			return "user/new";
		}
		String ruleError = superAdminRuleError(currentIsSuperAdmin(), null, userDTO.getRole());
		if (ruleError == null) {
			ruleError = applySupervisorRules(userDTO);
		}
		if (ruleError != null) {
			model.addAttribute("message_error", ruleError);
			return "user/new";
		}
		String login = userDTO.getLogin();
		String contact = userDTO.getPhoneContact();

		AppUser user = appuserService.findUserByLogin(login);
		if (user != null) {
			model.addAttribute("message_error", "Ce login est dejà utilisé");
			return "user/new";
		}
		user = appuserService.findUserByPhoneContact(contact);
		if (user != null) {
			model.addAttribute("message_error", "Ce contact est dejà utilisé");
			return "user/new";
		}
		String password = userDTO.getPassword();
		String repassword = userDTO.getRepassword();
		if (!password.equals(repassword)) {
			model.addAttribute("message_error", "Mots de passe non concordants");
			return "user/new";
		}
		AppUser u = new AppUser();
		u.setPassword(password);
		u.setFirstName(userDTO.getFirstName());
		u.setLastName(userDTO.getLastName());
		u.setPhoneContact(contact);
		u.setLogin(login);
		u.setRole(userDTO.getRole().getRole());
		u.setUserType(userDTO.getUserType().getType());
		u.setUserLevel(userDTO.getUserLevel().getLevel());
		u.setPasswordExpireAt(userDTO.getPasswordExpireAt());
		u.setCreatedAt(new java.util.Date());
		u.setIsActive(userDTO.isActive());
		u.setIsLocked(userDTO.isLocked());
		try {
			u = appuserService.create(u, true);
			if (userDTO.getRole().isZoneSupervisor()) {
				appuserService.replaceZoneSupervisorAssignments(u.getId(), userDTO.getRole(),
						supervisorZones(userDTO));
			}
		} catch (Exception e) {
			model.addAttribute("message_error", e.getMessage());
			return "user/new";
		}
		model.addAttribute("message_success", "Ajout effectué avec succès");

		model.addAttribute("userDTO", new UserDTO());
		return "user/new";
	}

	@GetMapping(value = "/new")
	public String newAppUser(Model model) {
		model.addAttribute("userDTO", new UserDTO());
		prepareUserForm(model, null);
		return "user/new";
	}

	@AdminRead
	@GetMapping(value = "")
	public String getAllAppUser(Model model) {
		// Filter options for the redesigned admin index. The actual user list
		// is loaded asynchronously via /appuser/data (DataTables server-side).
		model.addAttribute("userRoles", UserRole.values());
		model.addAttribute("roleLabels", UserRole.labels());
		model.addAttribute("userStatuses", org.itech.labSampleTracker.enums.UserStatus.values());
		model.addAttribute("userTypes", UserType.values());
		model.addAttribute("regions", regionService.getRegionIdAndName());
		model.addAttribute("districts", districtService.getDistrictIdAndNames());
		model.addAttribute("labs", labService.getLabIdAndNames());
		return "user/index";
	}

	/**
	 * JSON endpoint feeding the DataTables-driven admin user list.
	 */
	@AdminRead
	@GetMapping(value = "/data", produces = "application/json")
	@org.springframework.web.bind.annotation.ResponseBody
	public java.util.Map<String, Object> getUsersData(
			@org.springframework.web.bind.annotation.RequestParam(name = "draw", defaultValue = "1") int draw,
			@org.springframework.web.bind.annotation.RequestParam(name = "start", defaultValue = "0") int start,
			@org.springframework.web.bind.annotation.RequestParam(name = "length", defaultValue = "25") int length,
			@org.springframework.web.bind.annotation.RequestParam(name = "search_text", required = false) String searchText,
			@org.springframework.web.bind.annotation.RequestParam(name = "role", required = false) List<String> roles,
			@org.springframework.web.bind.annotation.RequestParam(name = "status", required = false) String statusCode,
			@org.springframework.web.bind.annotation.RequestParam(name = "region", required = false) Integer regionId,
			@org.springframework.web.bind.annotation.RequestParam(name = "district", required = false) Integer districtId,
			@org.springframework.web.bind.annotation.RequestParam(name = "lab", required = false) Integer labId) {

		String search = (searchText == null || searchText.isBlank()) ? null : searchText.trim();
		org.itech.labSampleTracker.enums.UserStatus status = org.itech.labSampleTracker.enums.UserStatus
				.fromCode(statusCode);
		boolean rolesActive = roles != null && !roles.isEmpty();
		List<String> effectiveRoles = rolesActive ? roles : List.of("__none__");

		int page = length > 0 ? (start / length) : 0;
		org.springframework.data.domain.Pageable pageable =
				org.springframework.data.domain.PageRequest.of(page, length > 0 ? length : 25);

		org.springframework.data.domain.Page<java.util.Map<String, Object>> p = appuserService
				.findUsersAdvanced(pageable, search, effectiveRoles, rolesActive,
						status == null ? null : status.name(), regionId, districtId, labId);

		// Statut unique par priorité, avec son libellé et son infobulle.
		List<java.util.Map<String, Object>> rows = p.getContent().stream().map(r -> {
			java.util.Map<String, Object> row = new java.util.LinkedHashMap<>(r);
			org.itech.labSampleTracker.enums.UserStatus st = org.itech.labSampleTracker.enums.UserStatus.of(
					(Boolean) r.get("is_active"), (Boolean) r.get("is_locked"), (Boolean) r.get("password_reset"));
			row.put("status", st.name());
			row.put("status_label", st.getLabel());
			row.put("status_tooltip", st.tooltip((String) r.get("lock_reason"), (java.util.Date) r.get("locked_at")));
			return row;
		}).toList();

		java.util.Map<String, Object> out = new java.util.LinkedHashMap<>();
		out.put("draw", draw);
		out.put("recordsTotal", p.getTotalElements());
		out.put("recordsFiltered", p.getTotalElements());
		out.put("data", rows);
		return out;
	}

	/**
	 * Toggle the active flag of the given user.
	 * If the user becomes inactive, their web sessions are revoked immediately.
	 */
	@PostMapping(value = "/{id}/toggle-active", produces = "application/json")
	@org.springframework.web.bind.annotation.ResponseBody
	public java.util.Map<String, Object> toggleActive(@PathVariable("id") Integer id) {
		AppUser u = appuserService.findUserById(id).orElse(null);
		if (u == null) {
			throw new ResourceNotFoundException("Utilisateur introuvable");
		}
		boolean wasActive = Boolean.TRUE.equals(u.getIsActive());
		u.setIsActive(!wasActive);
		u.setLastUpdatedAt(new java.util.Date());
		u.setLastUpdatedBy(this.getCurrentUserId());
		appuserService.update(u, false);
		if (wasActive) {
			// User was just deactivated → kill its sessions
			userSessionManagementService.revokeSessionsFor(u.getLogin());
		}
		return java.util.Map.of("id", id, "isActive", !wasActive);
	}

	/**
	 * Toggle the locked flag of the given user.
	 * Locking a user also revokes its active web sessions.
	 */
	@PostMapping(value = "/{id}/toggle-lock", produces = "application/json")
	@org.springframework.web.bind.annotation.ResponseBody
	public java.util.Map<String, Object> toggleLock(@PathVariable("id") Integer id) {
		AppUser u = appuserService.findUserById(id).orElse(null);
		if (u == null) {
			throw new ResourceNotFoundException("Utilisateur introuvable");
		}
		boolean wasLocked = Boolean.TRUE.equals(u.getIsLocked());
		u.setIsLocked(!wasLocked);
		recordLock(u, !wasLocked);
		u.setLastUpdatedAt(new java.util.Date());
		u.setLastUpdatedBy(this.getCurrentUserId());
		appuserService.update(u, false);
		if (!wasLocked) {
			userSessionManagementService.revokeSessionsFor(u.getLogin());
		} else {
			// Déverrouillé : il n'est plus annoncé bloqué à la connexion.
			loginAttempts.reset(u.getLogin());
		}
		return java.util.Map.of("id", id, "isLocked", !wasLocked);
	}

	/**
	 * Admin-driven password reset: generates a temporary password, persists
	 * it (hashed), revokes sessions and returns the plaintext password once
	 * so the admin can communicate it to the user out-of-band.
	 *
	 * The user must change it at next login (passwordExpireAt = today).
	 */
	@PostMapping(value = "/{id}/reset-password", produces = "application/json")
	@org.springframework.web.bind.annotation.ResponseBody
	public java.util.Map<String, Object> resetPassword(@PathVariable("id") Integer id) {
		AppUser u = appuserService.findUserById(id).orElse(null);
		if (u == null) {
			throw new ResourceNotFoundException("Utilisateur introuvable");
		}
		String temporary = generateTemporaryPassword();
		u.setPassword(temporary);
		// Le mot de passe temporaire doit permettre de se connecter : le
		// changement est imposé à la première connexion (password_reset, cf.
		// PasswordChangeInterceptor), pas par une expiration immédiate qui
		// rendait le compte inutilisable. Une expiration déjà atteinte est levée.
		u.setPasswordReset(true);
		if (u.getPasswordExpireAt() != null && !u.getPasswordExpireAt().after(new java.util.Date())) {
			u.setPasswordExpireAt(null);
		}
		u.setLastUpdatedAt(new java.util.Date());
		u.setLastUpdatedBy(this.getCurrentUserId());
		appuserService.update(u, true); // crypt the new password
		userSessionManagementService.revokeSessionsFor(u.getLogin());
		log.info("Admin {} reset password for user {} (id={})",
				this.getUsername(), u.getLogin(), id);
		return java.util.Map.of("id", id, "login", u.getLogin(), "temporaryPassword", temporary);
	}

	/**
	 * Generates a 12-character temporary password matching the policy
	 * (1 upper, 1 lower, 1 digit, 1 special).
	 */
	private static String generateTemporaryPassword() {
		final String upper = "ABCDEFGHJKLMNPQRSTUVWXYZ";
		final String lower = "abcdefghijkmnopqrstuvwxyz";
		final String digits = "23456789";
		final String specials = "@#$%&*!";
		final String all = upper + lower + digits + specials;
		java.security.SecureRandom rnd = new java.security.SecureRandom();
		StringBuilder sb = new StringBuilder(12);
		sb.append(upper.charAt(rnd.nextInt(upper.length())));
		sb.append(lower.charAt(rnd.nextInt(lower.length())));
		sb.append(digits.charAt(rnd.nextInt(digits.length())));
		sb.append(specials.charAt(rnd.nextInt(specials.length())));
		for (int i = 0; i < 8; i++) {
			sb.append(all.charAt(rnd.nextInt(all.length())));
		}
		// Shuffle (Fisher-Yates) so the predictable position of the 4
		// guaranteed-class characters is not at the start.
		char[] arr = sb.toString().toCharArray();
		for (int i = arr.length - 1; i > 0; i--) {
			int j = rnd.nextInt(i + 1);
			char tmp = arr[i]; arr[i] = arr[j]; arr[j] = tmp;
		}
		return new String(arr);
	}

	@GetMapping(value = "/update/{id}")
	public String getOneAppUser(@PathVariable("id") Integer id, Model model) {
		appUser = new AppUser();
		UserDTO userDTO = new UserDTO();
		prepareUserForm(model, null);
		try {
			appUser = accountService.getOne(id);
			if (ObjectUtils.isEmpty(appUser)) {
				throw new ResourceNotFoundException("Impossible de restituer les données de l'utilisateur");
			}
		} catch (Exception ex) {
			model.addAttribute("message_error", ex.getMessage());
			return "user/edit";
		}
		prepareUserForm(model, appUser.getRole());
		BeanUtils.copyProperties(appUser, userDTO);
		userDTO.setRole(UserRole.get(appUser.getRole()));
		userDTO.setUserType(UserType.get(appUser.getUserType()));
		userDTO.setUserLevel(UserLevel.get(appUser.getUserLevel()));
		userDTO.setRegions(appuserService.getUserRegions(id).stream().map(AppUserHasRegion::getRegionId).toList());
		userDTO.setDistricts(
				appuserService.getUserDistricts(id).stream().map(AppUserHasDistrict::getDistrictId).toList());
		userDTO.setRepassword(null);
		addStatus(model, appUser);
		model.addAttribute("userDTO", userDTO);
		return "user/edit";
	}

	@PostMapping(value = "/update/{id}")
	public String updateAppUser(@PathVariable("id") Integer id, Model model, UserDTO userDTO) {
		prepareUserForm(model, null);
		try {
			AppUser updatedUser = appuserService.findUserById(id).orElse(null);
			if (ObjectUtils.isEmpty(updatedUser)) {
				model.addAttribute("message_error", "Utilisateur non trouvé");
				return "user/edit";
			}
			prepareUserForm(model, updatedUser.getRole());
			// Snapshot of state BEFORE update — used to detect changes that
			// should trigger session revocation (deactivation, lock, role change).
			boolean wasActive = Boolean.TRUE.equals(updatedUser.getIsActive());
			boolean wasLocked = Boolean.TRUE.equals(updatedUser.getIsLocked());
			String previousRole = updatedUser.getRole();
			String previousLogin = updatedUser.getLogin();
			// Le champ Identifiant est désactivé dans le formulaire, donc jamais
			// soumis : on le reprend de la base (il n'est pas modifiable).
			userDTO.setLogin(previousLogin);
			String ruleError = superAdminRuleError(currentIsSuperAdmin(), previousRole, userDTO.getRole());
			if (ruleError == null) {
				ruleError = applySupervisorRules(userDTO);
			}
			if (ruleError != null) {
				model.addAttribute("message_error", ruleError);
				return "user/edit";
			}
			appUser = new AppUser();
			AppUser u = appuserService.findUserByLogin(userDTO.getLogin());
			if (u != null && !userDTO.getLogin().equalsIgnoreCase(u.getLogin())) {
				model.addAttribute("message_error", "Ce login est dejà utilisé");
				return "user/edit";
			}

			u = appuserService.findUserByPhoneContact(userDTO.getPhoneContact());
			if (u != null && !userDTO.getPhoneContact().equalsIgnoreCase(u.getPhoneContact())) {
				model.addAttribute("message_error", "Ce contact est dejà utilisé");
				return "user/edit";
			}
			boolean passwordMustBeCrypt = false;
			updatedUser.setIsActive(userDTO.isActive());
			updatedUser.setFirstName(userDTO.getFirstName());
			updatedUser.setLastName(userDTO.getLastName());
			if (userDTO.isLocked() != Boolean.TRUE.equals(updatedUser.getIsLocked())) {
				recordLock(updatedUser, userDTO.isLocked());
			}
			updatedUser.setIsLocked(userDTO.isLocked());
			if (StringUtils.isNotEmpty(userDTO.getPassword())) { // si le mot de passe est defini lors de la
																	// modification alors on met a jour le mot de passe.
				String password = userDTO.getPassword();
				String repassword = userDTO.getRepassword();
				if (!password.equals(repassword)) {
					throw new RuntimeException("Mots de passe non concordants");
				}
				updatedUser.setPassword(userDTO.getPassword());
				passwordMustBeCrypt = true;

			} else {
				passwordMustBeCrypt = false;
			}
			updatedUser.setPasswordExpireAt(userDTO.getPasswordExpireAt());
			updatedUser.setPhoneContact(userDTO.getPhoneContact());

			updatedUser.setLastUpdatedBy(this.getCurrentUserId());
			updatedUser.setLastUpdatedAt(new java.util.Date());
			updatedUser.setRole(userDTO.getRole().getRole());
			updatedUser.setUserType(userDTO.getUserType().getType());
			updatedUser.setUserLevel(userDTO.getUserLevel().getLevel());
			appUser = appuserService.create(updatedUser, passwordMustBeCrypt);
			addStatus(model, appUser);
			if (userDTO.getRole().isZoneSupervisor()) {
				appuserService.replaceZoneSupervisorAssignments(id, userDTO.getRole(), supervisorZones(userDTO));
			}

			// Force-logout the user from any active web session when an admin
			// deactivates the account, locks it, changes its role or resets
			// its password — so the new state takes effect immediately.
			boolean nowInactive = !userDTO.isActive() && wasActive;
			boolean nowLocked = userDTO.isLocked() && !wasLocked;
			if (wasLocked && !userDTO.isLocked()) {
				loginAttempts.reset(previousLogin);
			}
			boolean roleChanged = previousRole != null
					&& !previousRole.equals(userDTO.getRole().getRole());
			boolean passwordChanged = passwordMustBeCrypt;
			if (nowInactive || nowLocked || roleChanged || passwordChanged) {
				userSessionManagementService.revokeSessionsFor(previousLogin);
			}

		} catch (Exception e) {
			model.addAttribute("message_error", e.getMessage());
			return "user/edit";
		}
		model.addAttribute("user", appUser);
		model.addAttribute("message_success", "Modification effectuée avec succès");
		return "user/edit";
	}

	@GetMapping("/profile/edit")
	@PreAuthorize("isAuthenticated()")
	public String showProfile(Model model) {
		ProfileDTO userDTO = new ProfileDTO();
		model.addAttribute("user", userDTO);
		try {
			AppUser currentUser = accountService.findUserById(getCurrentUserId()).orElse(null);
			if (currentUser != null) {
				userDTO.setId(currentUser.getId());
				BeanUtils.copyProperties(currentUser, userDTO, "password,repassword,role");
				model.addAttribute("user", userDTO);

				// Extra read-only info displayed on the profile page
				model.addAttribute("currentRole", UserRole.labelOf(currentUser.getRole()));
				model.addAttribute("currentUserType", currentUser.getUserType());
				model.addAttribute("currentUserLevel", currentUser.getUserLevel());
				model.addAttribute("isActive", currentUser.getIsActive());
				model.addAttribute("isLocked", currentUser.getIsLocked());
				model.addAttribute("lastLogin", currentUser.getLastLogin());
				model.addAttribute("passwordExpireAt", currentUser.getPasswordExpireAt());

				// Resolved accessible zones (with inheritance) for the current user.
				org.itech.labSampleTracker.service.security.UserScopeService.Scope scope =
						userScopeService.resolve(currentUser.getId());
				if (scope.isGlobal()) {
					model.addAttribute("scopeGlobal", true);
				} else {
					model.addAttribute("scopeGlobal", false);
					model.addAttribute("accessibleRegionCount", scope.getRegionIds().size());
					model.addAttribute("accessibleDistrictCount", scope.getDistrictIds().size());
					model.addAttribute("accessibleSiteCount", scope.getSiteIds().size());
					model.addAttribute("accessibleLabCount", scope.getLabIds().size());
					model.addAttribute("accessibleCircuitCount", scope.getCircuitIds().size());
				}
			}
		} catch (Exception e) {
			log.warn("showProfile failed for current user: {}", e.getMessage(), e);
			model.addAttribute("message_error", e.getMessage());
			model.addAttribute("user", new ProfileDTO());
		}
		return "user/profile";
	}

	@PostMapping("/profile/edit")
	@PreAuthorize("isAuthenticated()")
	public String editProfile(Model model, @Valid @ModelAttribute("user") ProfileDTO user, BindingResult result) {
		if (!this.isGlobalRole()) {
			if (!Objects.equals(this.getCurrentUserId(), user.getId())) {
				throw new AccessDeniedException("Impossible de modifier les informations de cet utilisateur");
			}
		}
		if (result.hasErrors()) {
			// Retour au formulaire, avec le message de chaque champ en erreur.
			model.addAttribute("form_errors", org.itech.labSampleTracker.helper.FormErrors.messages(result));
			return "user/profile";
		}
		appUser = new AppUser();
		try {
			accountService.findUserById(user.getId()).ifPresent(updatedUser -> {
				updatedUser.setPhoneContact(user.getPhoneContact());
				updatedUser.setLastName(user.getLastName());
				updatedUser.setFirstName(user.getFirstName());

				boolean passwordMustBeCrypt = false;
				if (StringUtils.isNotEmpty(user.getPassword())) { // si le mot de passe est defini lors de la
					// modification alors on met a jour le mot de passe.
					String password = user.getPassword();
					String repassword = user.getRepassword();
					if (!password.equals(repassword)) {
						throw new RuntimeException("Mots de passe non concordants");
					}
					updatedUser.setPassword(user.getPassword());
					passwordMustBeCrypt = true;

				} else {
					passwordMustBeCrypt = false;
				}
				updatedUser.setLastUpdatedBy(this.getCurrentUserId());
				updatedUser.setLastUpdatedAt(new java.util.Date());
				appUser = accountService.update(updatedUser, passwordMustBeCrypt);
			});
		} catch (Exception e) {
			model.addAttribute("message_error", e.getMessage());
			model.addAttribute("user", new ProfileDTO());
		}
		model.addAttribute("user", user);
		model.addAttribute("message_success", "Modification effectuée avec succès");
		return "user/profile";
	}

	@GetMapping("/edit_org/{userId}")
	public String editUserOrg(Model model, @PathVariable("userId") Integer userId) {
		appUser = new AppUser();
		model.addAttribute("regions", regionService.getRegionIdAndName());
		model.addAttribute("districts", districtService.getDistrictIdAndNames());
		model.addAttribute("sites", siteService.getSiteIdAndNames());
		model.addAttribute("labs", labService.getLabIdAndNames());
		model.addAttribute("circuits", circuitService.getCircuitIdAndNumber());
		UserOrgDTO userOrg = new UserOrgDTO();
		try {
			appUser = accountService.getOne(userId);
			if (ObjectUtils.isEmpty(appUser)) {
				throw new ResourceNotFoundException("Utilisateur non trouvé");
			}
			if (appUser.getUserLevel().equals("REGION")) {
				List<AppUserHasRegion> appUserHasRegions = appuserService.getUserRegions(userId);
				List<Integer> usersRegions = appUserHasRegions.stream().map(e -> e.getRegionId())
						.collect(Collectors.toList());
				userOrg.setRegions(usersRegions);
			} else if (appUser.getUserLevel().equals("DISTRICT")) {
				List<AppUserHasDistrict> appUserHasDistricts = appuserService.getUserDistricts(userId);
				List<Integer> userDistricts = appUserHasDistricts.stream().map(e -> e.getDistrictId())
						.collect(Collectors.toList());
				userOrg.setDistricts(userDistricts);
			} else if (appUser.getUserLevel().equals("SITE")) {
				List<AppUserHasSite> appUserHasSites = appuserService.getUserSites(userId);
				List<Integer> usersSites = appUserHasSites.stream().map(e -> e.getSiteId())
						.collect(Collectors.toList());
				userOrg.setSites(usersSites);
			} else if (appUser.getUserLevel().equals("LABO")) {
				List<AppUserHasLab> appUserHasLabs = appuserService.getUserLabs(userId);
				List<Integer> usersLabs = appUserHasLabs.stream().map(e -> e.getLabId()).collect(Collectors.toList());
				userOrg.setLabs(usersLabs);
			} else if (appUser.getUserLevel().equals("CIRCUIT")) {
				List<AppUserHasCircuit> appUserHasCircuits = appuserService.getUserCircuits(userId);
				List<Integer> usersCircuits = appUserHasCircuits.stream().map(e -> e.getCircuitId())
						.collect(Collectors.toList());
				userOrg.setCircuits(usersCircuits);
			}
		} catch (Exception ex) {
			System.out.println(ex.getMessage());
			model.addAttribute("message_error", ex.getMessage());
			return "user/edit_user_org";
		}

		model.addAttribute("user", appUser);
		model.addAttribute("userOrg", userOrg);

		return "user/edit_user_org";
	}

	@PostMapping("/edit_org/{userId}")
	public String updateUserOrg(Model model, @PathVariable Integer userId, UserOrgDTO userOrg) {
		appUser = new AppUser();
		model.addAttribute("regions", regionService.getRegionIdAndName());
		model.addAttribute("districts", districtService.getDistrictIdAndNames());
		model.addAttribute("sites", siteService.getSiteIdAndNames());
		model.addAttribute("labs", labService.getLabIdAndNames());
		model.addAttribute("circuits", circuitService.getCircuitIdAndNumber());
		model.addAttribute("userOrg", userOrg);

		try {
			appUser = accountService.getOne(userId);
			if (ObjectUtils.isEmpty(appUser)) {
				throw new ResourceNotFoundException("Utilisateur non trouvé");
			}
			model.addAttribute("user", appUser);
			UserRole role = UserRole.get(appUser.getRole());
			if (role != null && role.isZoneSupervisor()) {
				// Mêmes règles que le formulaire de compte : au moins une zone,
				// et aucune affectation d'un autre niveau.
				UserDTO zones = new UserDTO();
				zones.setRole(role);
				zones.setRegions(userOrg.getRegions());
				zones.setDistricts(userOrg.getDistricts());
				String ruleError = applySupervisorRules(zones);
				if (ruleError != null) {
					model.addAttribute("message_error", ruleError);
					return "user/edit_user_org";
				}
				appuserService.replaceZoneSupervisorAssignments(userId, role, supervisorZones(zones));
				model.addAttribute("message_success", "Opération effectuée avec succès");
				return "user/edit_user_org";
			}
			if (appUser.getUserLevel().equals("REGION")) {
				appuserService.addRegionsToUser(userId, userOrg.getRegions());
			} else if (appUser.getUserLevel().equals("DISTRICT")) {
				appuserService.addDistrictsToUser(userId, userOrg.getDistricts());
			} else if (appUser.getUserLevel().equals("SITE")) {
				appuserService.addSitesToUser(userId, userOrg.getSites());
			} else if (appUser.getUserLevel().equals("LABO")) {
				appuserService.addLabsToUser(userId, userOrg.getLabs());
			} else if (appUser.getUserLevel().equals("CIRCUIT")) {
				appuserService.addCircuitsToUser(userId, userOrg.getCircuits());
			}
			model.addAttribute("message_success", "Opération effectuée avec succès");
		} catch (Exception ex) {
			ex.printStackTrace();
			model.addAttribute("message_error", ex.getMessage());
			return "user/edit_user_org";
		}

		return "user/edit_user_org";
	}

	/**
	 * Page dédiée au changement de mot de passe (self-service).
	 * Accessible à tout utilisateur authentifié pour son propre compte.
	 */
	@GetMapping("/profile/password")
	@PreAuthorize("isAuthenticated()")
	public String showChangePassword(Model model) {
		final ChangePasswordDTO dto = new ChangePasswordDTO();
		dto.setUserId(this.getCurrentUserId());
		model.addAttribute("changePassword", dto);
		AppUser current = accountService.findUserById(getCurrentUserId()).orElse(null);
		if (current != null) {
			model.addAttribute("currentLogin", current.getLogin());
			model.addAttribute("passwordChangeRequired", Boolean.TRUE.equals(current.getPasswordReset()));
		}
		return "user/change_password";
	}

	@PostMapping("/profile/password")
	@PreAuthorize("isAuthenticated()")
	public String changePassword(
			@Valid @ModelAttribute("changePassword") ChangePasswordDTO dto,
			BindingResult result, Model model, jakarta.servlet.http.HttpSession session) {
		final int currentUserId = this.getCurrentUserId();

		// Toujours résoudre l'identité depuis la session — on ignore tout
		// userId envoyé par le client pour éviter qu'un utilisateur change
		// le mot de passe de quelqu'un d'autre via un payload forgé.
		AppUser user = accountService.findUserById(currentUserId).orElse(null);
		if (user == null) {
			throw new AccessDeniedException("Session invalide");
		}
		model.addAttribute("currentLogin", user.getLogin());
		model.addAttribute("passwordChangeRequired", Boolean.TRUE.equals(user.getPasswordReset()));

		if (result.hasErrors()) {
			return "user/change_password";
		}

		// 1. Vérifier l'ancien mot de passe
		if (!bCryptPasswordEncoder.matches(dto.getOldPassword(), user.getPassword())) {
			result.rejectValue("oldPassword", "invalid", "Mot de passe actuel incorrect");
			log.warn("changePassword: ancien mot de passe incorrect pour user '{}'", user.getLogin());
			return "user/change_password";
		}

		// 2. Confirmation
		if (!java.util.Objects.equals(dto.getPassword(), dto.getRepassword())) {
			result.rejectValue("repassword", "mismatch",
					"Le mot de passe et sa confirmation ne correspondent pas");
			return "user/change_password";
		}

		// 3. Refuser un mot de passe identique à l'ancien (anti-recyclage minimal)
		if (bCryptPasswordEncoder.matches(dto.getPassword(), user.getPassword())) {
			result.rejectValue("password", "same",
					"Le nouveau mot de passe doit être différent de l'ancien");
			return "user/change_password";
		}

		// 4. Persistance
		user.setPassword(dto.getPassword());
		// On force une nouvelle date d'expiration loin dans le futur (= reset
		// du compteur d'expiration). Si on veut un jour activer la rotation
		// périodique, on enrichira ici (passwordExpireAt = +N jours).
		// Le mot de passe temporaire d'une réinitialisation est remplacé :
		// l'accès aux autres pages est rendu (PasswordChangeInterceptor).
		user.setPasswordReset(false);
		session.setAttribute(org.itech.labSampleTracker.security.PasswordChangeInterceptor.SESSION_FLAG, false);
		model.addAttribute("passwordChangeRequired", false);
		user.setLastUpdatedAt(new java.util.Date());
		user.setLastUpdatedBy(currentUserId);
		appuserService.update(user, true); // true = bcrypt-hash le password

		// 5. Sécurité : invalider toute autre session active du même user
		// (autre device, autre navigateur). La session courante est exclue de
		// la révocation : l'utilisateur reste connecté avec son nouveau mot de passe.
		try {
			userSessionManagementService.revokeSessionsFor(user.getLogin(), session.getId());
		} catch (Exception ex) {
			log.warn("changePassword: échec de la révocation des sessions pour user '{}'", user.getLogin(), ex);
		}

		log.info("changePassword: mot de passe mis à jour pour user '{}'", user.getLogin());

		// Re-set un DTO vide pour ne pas re-afficher les anciens mots de passe
		// dans le formulaire après succès.
		ChangePasswordDTO cleaned = new ChangePasswordDTO();
		cleaned.setUserId(currentUserId);
		model.addAttribute("changePassword", cleaned);
		model.addAttribute("message_success", "Mot de passe modifié avec succès. "
				+ "Vos autres sessions ont été déconnectées.");
		return "user/change_password";
	}

}
