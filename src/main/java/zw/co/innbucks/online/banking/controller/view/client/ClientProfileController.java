package zw.co.innbucks.online.banking.controller.view.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.UserProfileAccessService;
import zw.co.innbucks.online.banking.util.WebUtil;

/**
 * My Profiles — every profile this user can act at, in one place: balances, and how much work is waiting
 * at each. The page a multi-profile approver opens first, instead of logging in twice to find out.
 */
@Slf4j
@Controller
@RequiredArgsConstructor
@RequestMapping(path = "/profiles")
public class ClientProfileController {

	private final UserProfileAccessService profileAccessService;
	private final SystemSettingService       systemSettingService;

	@GetMapping
	public ModelAndView index() {

		// The flag is not merely cosmetic here: with the feature off there is no switcher and no way back, so
		// send the user to a page that still works rather than a dead end.
		if (!systemSettingService.isFeatureEnabled(SystemSettingService.MULTI_PROFILE_ACCESS_ENABLED_KEY)) {
			return new ModelAndView("redirect:/");
		}

		var profiles = profileAccessService.getProfileOverview(WebUtil.getUserId());

		// A user with only their default profile has nothing to compare or switch to — this page would show them
		// a single card telling them what they already know.
		if (profiles.size() < 2) {
			return new ModelAndView("redirect:/");
		}

		var modelView = new ModelAndView("client/profiles");
		modelView.addObject("profiles", profiles);
		modelView.addObject("activeParticipantId", WebUtil.getParticipantId());

		return modelView;
	}
}
