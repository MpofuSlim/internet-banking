# ABC Holdings — linked accounts snapshot before invoice-discounting UAT prep

Captured 2026-08-25 from Back Office -> Corporates -> ABC Holdings -> Accounts, before
unlinking everything except the one BR-supplied USD account for the invoice-discounting
demo. Participant id `860251a7-7d1b-4c5d-89b5-715921357c32`.

**Why this file exists:** the dev database is shared with the deployed dev instance, and
ABC Holdings is the main corporate fixture for batch payments, transfers, standing orders
and ZIPIT. Re-link from this list to put the fixture back.

Account numbers are unmasked here deliberately — the Accounts table masks them, so a
screenshot is not enough to restore from. These are dev fixtures only.

| Account number | Ccy | Type | Access | Default | Name | Linked-account id |
|---|---|---|---|---|---|---|
| 0153321742001 | USD | MAPUSD | READ-ONLY | yes | Langton Napawa | 449c3f94-aeb0-4e70-83dc-6695b63a1bb9 |
| 2004280266090 | USD | WALLET | FULL | | Acme Corporation | db35d519-ec2a-45e3-a48c-2aee8814e66e |
| 3008608473674 | USD | WALLET | READ-ONLY | | Client Name Client Surname | eba36399-78ba-4ce1-a718-c980b23a0b29 |
| 0100140914401 | ZWG | ZIGP | FULL | | Isaac Mukonzi Tapera | 717d94d6-c57a-4416-9137-c92b07fdb7e2 |
| 0199403654901 | USD | FCADUS | READ-ONLY | | Probrands Private Limited | 90fc7322-d310-4e28-9b77-e98a08a548d6 |
| 0131107215701 | USD | MBAUSD | READ-ONLY | | Simbisa Brands - Invercage Investments | 6b81ea96-946a-483f-938d-45f882e6d3b0 |
| 0100201221601 | ZWG | ZIGB | READ-ONLY | | Multi Dynamics Investments (private) Limited | 42cf2e06-ca4b-45a3-9ff1-724a6dd52917 |
| 0100207215701 | ZWG | ZIGB | FULL | | Simbisa Brands - Invercage Investments | 36ee4c15-b601-4ba6-838e-33772e296170 |
| 0153304491501 | USD | MAPUSD | FULL | | Witness Muchimba | c72070d3-4b20-4aee-80a1-7479b2de0bf4 |
| 0155507215701 | USD | IMA | FULL | | Simbisa Brands - Invercage Investments | 738662d0-38e1-45ad-8ddc-0b9280053093 |
| 3002540102404 | USD | WALLET | FULL | | Tendekaimunashe Makumbe Charles | cf7afef9-ec56-4208-b3e4-086f2ec3f29f |
| 3007590905484 | ZWG | WALLET | FULL | | Tende Maku | 0f0eec6c-626e-44f0-949e-813b767e428a |
| 2002560055445 | USD | WALLET | FULL | | Agibu Technologies | 76b80541-bb7f-44ca-8e17-db26f6f2998d |
| 3000523807500 | USD | WALLET | FULL | | Tendai Samukute | d36be23e-0468-41a8-9848-efbcef654006 |

Total: 14 (8 bank accounts + 6 wallets).

## Other ABC Holdings state at capture time

- Authorization: **Simple**
- Two-Factor Auth: **Disabled**
- RTGS STP: automatic processing enabled
- 4 linked users
- All client-feature exceptions: "Follow corporates" (no per-client override set)

## Target state for the demo

- Bankers Realm client id: **002624** (BR-supplied)
- Only linked account: **010060026240001** (USD)
