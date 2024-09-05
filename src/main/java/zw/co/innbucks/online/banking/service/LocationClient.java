package zw.co.innbucks.online.banking.service;

import org.springframework.cache.annotation.Cacheable;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import zw.co.innbucks.online.banking.config.FeignClientConfig;
import zw.co.innbucks.online.banking.domain.dto.LocationDto;

@FeignClient(value = "ipinfo-client", url = "https://ipinfo.io",
		configuration = FeignClientConfig.class)
public interface LocationClient {

	@GetMapping("/{clientIp}")
	@Cacheable(value = "ipLocation")
	LocationDto getLocation(@PathVariable("clientIp") String clientIp, @RequestParam("token") String token);

}
