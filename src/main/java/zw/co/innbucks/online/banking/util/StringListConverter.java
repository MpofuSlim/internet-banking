package zw.co.innbucks.online.banking.util;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

import java.util.Arrays;
import java.util.List;

import static java.util.Collections.emptyList;

@Converter
public class StringListConverter implements AttributeConverter<List<String>, String> {

	private static final String SPLIT_CHAR = ";";

	@Override
	public String convertToDatabaseColumn(List<String> dataList) {

		return !CollectionUtils.isEmpty(dataList) ? String.join(SPLIT_CHAR, dataList) : "";
	}

	@Override
	public List<String> convertToEntityAttribute(String data) {

		return StringUtils.hasText(data) ? Arrays.asList(data.split(SPLIT_CHAR)) : emptyList();
	}
}
