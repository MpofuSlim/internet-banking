package zw.co.innbucks.online.banking.service.impl;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.service.LocationClient;
import zw.co.innbucks.online.banking.service.LocationService;

import java.util.Locale;
import java.util.Objects;

import static zw.co.innbucks.online.banking.util.WebUtil.getClientIpAddress;

@Slf4j
@Service
@RequiredArgsConstructor
public class LocationServiceImpl implements LocationService {

	final LocationClient locationClient;
	final ServiceConfig  serviceConfig;

	@Override
	public String getUserLocation() {

		try {
			var location = locationClient.getLocation(getClientIpAddress(), serviceConfig.getIpInfoToken());

			if (Objects.nonNull(location) && StringUtils.hasText(location.getCountry())) {
				return String.format("City: %s, Region: %s and Country: %s", location.getCity(),
						location.getRegion(), getCountryName(location.getCountry()));
			}
		} catch (Exception e) {
			log.error("Error getting user location", e);
		}

		return "Unknown";
	}

	private String getCountryName(String code) {

		var locale = new Locale("", code);
		return locale.getDisplayCountry();
	}
}
