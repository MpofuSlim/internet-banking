package zw.co.innbucks.online.banking.domain.enums;

import java.util.Optional;

public enum AccountStatus {

	Active("AA"), Closed("AC");

	private final String description;

	AccountStatus(String description) {

		this.description = description;
	}

	public String getDescription() {

		return description;
	}

	public static Optional<AccountStatus> fromDescription(String description) {

		for (AccountStatus accountStatus : AccountStatus.values()) {
			if (accountStatus.getDescription().equalsIgnoreCase(description)) {
				return Optional.of(accountStatus);
			}
		}
		return Optional.empty();
	}
}
