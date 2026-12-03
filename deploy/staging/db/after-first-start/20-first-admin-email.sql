-- The app seeds its first admin with the email "banking.innbucks.co.zw" (no @, AppConfig), which no
-- mail server accepts, so that admin could never receive a sign-in code. Give it an address the mail
-- catcher takes. ".test" can never be delivered anywhere, even if real mail is switched on later.
UPDATE users SET email = 'admin@ib-admin-staging.test' WHERE email = 'banking.innbucks.co.zw';
