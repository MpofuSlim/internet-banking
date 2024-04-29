package zw.co.innbucks.web.banking.controller.api.client;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.web.banking.domain.dto.TransactionDto;
import zw.co.innbucks.web.banking.domain.mapper.TransactionMapper;
import zw.co.innbucks.web.banking.service.TransactionService;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/transaction/")
public class TransactionController {

	TransactionService service;
	TransactionMapper  mapper;

	@PostMapping(value = "initiate")
	void initiateTransaction(@RequestBody @Valid TransactionDto request) {

	}
}
