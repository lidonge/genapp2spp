#!/usr/bin/env python3
"""Compare the generated cobol2java oracle and S++ service on isolated H2 cases."""
import argparse
import base64
import hashlib
import json
import os
from pathlib import Path
import random
import subprocess

ROOT = Path(__file__).resolve().parents[1]
WORK = Path(os.environ.get("GENAPP_WORK", ROOT / ".work/genapp-feat-pilot"))
JAVA = Path(os.environ.get("JAVA_HOME", "/home/lidong/sppj/jdk/current")) / "bin/java"
PROGRAMS = ("LGACUS01", "LGICUS01", "LGAPOL01", "LGIPOL01", "LGUPOL01", "LGDPOL01")
REQUESTS = dict(zip(PROGRAMS, ("01ACUS", "01ICUS", "01AMOT", "01IMOT", "01UMOT", "01DMOT"), strict=True))
CUSTOMER_UPDATE = ("LGUCUS01", "LGUCDB01", "LGUCVS01")
PROGRAMS += CUSTOMER_UPDATE
REQUESTS.update(dict.fromkeys(CUSTOMER_UPDATE, "01UCUS"))
MENUS = ("LGTESTC1", "LGTESTP1", "LGTESTP3", "LGTESTP2", "LGTESTP4")
PROGRAMS += (*MENUS, "LGASTAT1", "LGICVS01", "LGIPVS01", "LGSETUP", "LGSTSQ", "LGWEBST5")


def inquiry_cases():
    rng = random.Random(20261204)
    customer_id = 1234567
    for index in range(64):
        key = customer_id + index
        hit = bool(index % 3)
        customer = [key, f"First{index}", f"Customer{index}", "1980-02-29", "Ridge",
                    "21A", "AB12CD", "0123456789", "07123456789", f"u{index}@example.test"]
        yield fixture(f"generated-{index:02}", rng, key if hit else key + 1,
                      rng.randint(90, 32500), [customer], 0 if hit else 1)
    customer = [customer_id, "ABCDEFGHIJ", "ABCDEFGHIJKLMNOPQRST", "2000-02-29", "",
                "10", "Q9", "HOME", "MOBILE", "demo@example.test"]
    for length in (0, 1, 18, 89, 90, 91, 233, 32500):
        expected = None if length == 0 else (98 if length < 90 else 0)
        yield fixture(f"length-{length}", rng, customer_id, length, [customer], expected)
    yield fixture("other-customer-key", rng, 9999999, 32500, [customer], 1)
    yield fixture("empty-table", rng, customer_id, 32500, [], 1)
    yield fixture("null-without-indicator", rng, customer_id, 32500,
                  [[*customer[:9], None]], 90)
    yield fixture("maximum-display-key-miss", rng, 9999999999, 32500, [customer], 1)
    yield fixture("maximum-display-key-hit", rng, 9999999999, 32500,
                  [[999999999, *customer[1:]]], 0)


def fixture(name, rng, key, length, customers, expected, program="LGICUS01", request=None, **seed):
    image = bytearray(rng.randbytes(32500))
    # Keep the initialized data prefix printable, including the request identifier.
    image[:233] = b"." * 233
    image[:18] = f"{request or REQUESTS[program]}77{key:010d}".encode()
    image[90:93] = b"314"
    return {"case": name, "program": program, "length": length, "customers": customers,
            "commarea": base64.b64encode(image).decode(), "expected": expected, **seed}


def put(image, offset, value, width=None):
    encoded = str(value).encode("ascii")
    width = width or len(encoded)
    image[offset:offset + width] = encoded.ljust(width, b" ")


def customer_add_cases(rng):
    for index in range(24):
        length = rng.randint(90, 32500)
        yield customer_input(rng, f"generated-{index:02}", length, "1960-04-30", index, 0)
    for size in (0, 18, 89, 90, 225, 32500):
        yield customer_input(rng, f"length-{size}", size, "2000-02-29", 0,
                             None if size == 0 else (98 if size < 90 else 0))
    yield customer_input(rng, "invalid-date", 32500, "2001-02-29", 0, 90)
    duplicated = customer_input(rng, "vsam-duplicate", 32500, "2000-02-29", 0,
                                {"code": 80, "abend": "LGV0"})
    duplicated["ksdsCustomer"] = [["0001000001", base64.b64encode(b" " * 225).decode()]]
    yield duplicated


def customer_input(rng, name, length, dob, index, expected):
    case = fixture(name, rng, 0, length, [], expected, "LGACUS01")
    image = bytearray(base64.b64decode(case["commarea"]))
    for offset, value, width in ((18, f"Name{index}", 10), (28, "Surname", 20), (48, dob, 10),
                                 (58, "Home", 20), (78, "12Q", 4), (82, "TEST", 8),
                                 (93, "07123456789", 20), (113, "02012345678", 20),
                                 (133, "seed@example.test", 100)):
        put(image, offset, value, width)
    case["commarea"] = base64.b64encode(image).decode()
    return case


def customer_update_cases(program, rng):
    def case(name, index, expected, *, length=225, key=1234567, db=True, vsam=True,
             dob="2000-02-29", request="01UCUS", reject_rewrite=False, write_db=True, write_vsam=True):
        row = [key % 1_000_000_000, "Before", "Customer", "1980-02-29", "Ridge",
               "21A", "AB12CD", "0123456789", "07123456789", "before@example.test"]
        result = customer_input(rng, name, length, dob, index, expected)
        result.update(program=program, customers=[row] if db else [],
                      writeCustomer=write_db and db and program != "LGUCVS01", writeVsam=write_vsam and vsam)
        image = bytearray(base64.b64decode(result["commarea"]))
        put(image, 0, request)
        put(image, 8, f"{key:010}")
        result["commarea"] = base64.b64encode(image).decode()
        if vsam:
            result["ksdsCustomer"] = [[f"{key:010}", base64.b64encode(b" " * 225).decode()]]
        if reject_rewrite:
            result["rejectCustomerRewrite"] = True
        return result

    success = 77 if program == "LGUCVS01" else 0
    for index in range(24):
        length = 225 if program == "LGUCVS01" else rng.randint(1, 32500)
        yield case(f"generated-{index:02}", index, success, length=length,
                   key=1234567 + index + (9_000_000_000 if index % 2 else 0))
    if program != "LGUCVS01":
        yield case("no-commarea", 0, None, length=0, write_db=False, write_vsam=False)
        yield case("one-byte-reported-length", 1, 0, length=1)
        yield case("db2-miss-still-rewrites-vsam", 2, 1, db=False)
        yield case("invalid-date-still-rewrites-vsam", 3, 90, dob="2001-02-29", write_db=False)
    if program == "LGUCUS01":
        yield case("lowercase-request", 4, 99, request="01ucus", write_db=False, write_vsam=False)
        yield case("inquiry-request", 5, 99, request="01ICUS", write_db=False, write_vsam=False)
    yield case("missing-vsam-backout", 6, {"code": 81, "abend": "LGV1"}, vsam=False, write_db=False)
    yield case("failed-vsam-rewrite-backout", 7, {"code": 82, "abend": "LGV2"},
               reject_rewrite=True, write_db=False, write_vsam=False)


def customer_menu_cases(rng):
    key = 1234567
    missing = "No data was returned."
    added = "New Customer Inserted"
    updated = "Customer details updated"
    invalid = "Please enter a valid option"
    row = [key, "Before", "Customer", "1980-02-29", "Ridge", "21A", "AB12CD",
           "0123456789", "07123456789", "a-long-address-for-customer@example.test"]
    mirror = [[f"{key:010}", base64.b64encode(b" " * 225).decode()]]

    def case(name, option, messages, *, index=0, seeded=True, vsam=True, length=32500,
             selected=key, date="2000-02-29", edit_key=key, control=(), expected_code=0, abend=""):
        contact = dict(firstName=f"Name{index}", lastName=f"Customer{index}", birthDate=date,
                       houseName="Oak", houseNumber="12A", postcode="q9ab", homePhone="01234567890",
                       mobilePhone="07123456789", email="abcdefghijklmnopqrstu@example.test")
        return fixture(
            name, rng, 0, length, [row] if seeded else [], {"code": expected_code, "abend": abend},
            "LGTESTC1", request="      ", ksdsCustomer=mirror if vsam else [],
            menu=dict(option=option, customerNumber=selected, **contact),
            edit=dict(option=option, customerNumber=edit_key, **contact),
            customerControl=list(control), expectedMessages=messages,
        )

    for index in range(32):
        option, messages = (("1", [""]), ("2", [added]), ("4", ["", updated]), ("3", [invalid]))[index % 4]
        yield case(f"generated-{index:02}", option, messages, index=index,
                   length=(0, 1, 225, 32500)[index // 4 % 4])
    yield case("inquiry-miss", "1", [missing], selected=key + 1)
    yield case("update-first-inquiry-miss", "4", [missing], seeded=False)
    yield case("invalid-option-empty", "", [invalid])
    yield case("invalid-add-date-rolls-back", "2", ["Error Adding Customer"], date="2001-02-29")
    yield case("invalid-update-date-keeps-vsam-write", "4", ["", "Error Updating Customer"], date="2001-02-29")
    yield case("edited-key-selected", "4", [""], edit_key=key + 1, expected_code=81, abend="LGV1")
    yield case("update-missing-vsam-backs-out", "4", [""], vsam=False, expected_code=81, abend="LGV1")
    duplicate = case("add-duplicate-vsam-backs-out", "2", [], seeded=False, expected_code=80, abend="LGV0")
    duplicate["ksdsCustomer"] = [["0001000001", mirror[0][1]]]
    yield duplicate
    yield case("controls-rewrite-first-matching-after-header", "2", [added], control=(
        [1, "**** GENAPP CNTL    "], [2, "LOW CUSTOMER=0000000001"], [3, "HIGH CUSTOMER=0000000300"],
        [4, "HIGH CUSTOMER=0000000400"],
    ))
    yield case("controls-skip-item-one-and-append", "2", [added], control=(
        [1, "HIGH CUSTOMER=0000000100"], [2, "OTHER"],
    ))


def motor_input(rng, program, name, length, expected, *, seeded=True, indexed=True, owner=True,
                old=False, invalid=False, request=None):
    customer_id = 1234567
    policy_id = 2020001
    stamp = "2025-01-02 03:04:05.123456"
    customer = [customer_id, "First", "Customer", "1980-02-29", "Ridge", "21A",
                "AB12CD", "0123456789", "07123456789", "demo@example.test"]
    case = fixture(name, rng, customer_id, length, [customer] if owner else [], expected, program, request)
    if seeded and owner:
        case["policies"] = [[policy_id, customer_id, "2025-01-01", "2027-01-01", "M",
                             stamp, 345, "BROKER", 111, 12]]
        case["motors"] = [[policy_id, "MODEL-A", "FIRST", 22000, "OLDREG", "WHITE", 1500, "2022-02-22", 500, 1]]
    if indexed:
        key = f"M{customer_id:010d}{policy_id:010d}"
        data = key.encode() + b"MODEL-A        FIRST          022000OLDREG "
        assert len(data) == 64
        case["ksdsPolicy"] = [[key, base64.b64encode(data).decode()]]
    image = bytearray(base64.b64decode(case["commarea"]))
    cells = [(18, f"{policy_id:010d}", 10), (28, "2026-12-04", 10), (38, "2027-12-04", 10),
             (48, "2025-01-02-03.04.05.123456" if not old else "2024-01-01-00.00.00.000000", 26),
             (74, "0000000789", 10), (84, "NEWBROKER", 10), (94, "000333", 6),
             (100, f"Make{rng.randrange(500)}", 15), (115, "NEXT", 15), (130, "065432", 6),
             (136, "NEWR", 7), (143, "Blue", 8), (151, "1600", 4),
             (155, "2023-12-31" if not invalid else "2023-02-29", 10),
             (165, "000800", 6), (171, "000002", 6)]
    for offset, value, width in cells:
        put(image, offset, value, width)
    case["commarea"] = base64.b64encode(image).decode()
    return case


def motor_menu_cases(rng):
    added = "New Motor Policy Inserted"
    deleted = "Motor Policy Deleted"
    updated = "Motor Policy Updated"
    missing = "No data was returned."
    invalid = "Please enter a valid option"

    def case(name, option, messages, *, index=0, length=32500, expected_code=0, abend="", **seed):
        row = motor_input(rng, "LGAPOL01", name, length, {"code": expected_code, "abend": abend}, **seed)
        fields = dict(option=option, customerNumber="0001234567", policyNumber="0002020001",
                      issueDate="2026-12-04", expiryDate="2027-12-04", make=f"MotorMake{index}overflow",
                      model=f"MotorModel{index}overflow", value="065432", registration="NEWR123",
                      colour="Blue", engineCapacity="00001600", manufactured="2024-02-29",
                      premium="000800", accidents="000002")
        row.update(program="LGTESTP1", menu=fields, edit={**fields, "policyNumber": "0009999999"},
                   expectedMessages=messages)
        return row

    for index in range(32):
        option, messages = (("1", [""]), ("2", [added]), ("3", [deleted, deleted]), ("4", ["", updated]))[index % 4]
        seeded = option != "2"
        yield case(f"generated-{index:02}", option, messages, index=index,
                   length=(0, 1, 225, 32500)[index // 4 % 4], seeded=seeded, indexed=seeded)
    yield case("option-invalid", "9", [invalid])
    yield case("option-empty", "", [invalid])
    yield case("inquiry-missing", "1", [missing], seeded=False, indexed=False)
    yield case("update-missing-inquiry", "4", [missing], seeded=False, indexed=False)
    yield case("add-missing-customer", "2", ["Customer does not exist"], seeded=False, indexed=False, owner=False)
    bad_issue = case("add-invalid-issue", "2", ["Error Adding Motor Policy"], seeded=False, indexed=False)
    bad_issue["menu"]["issueDate"] = "2001-02-29"
    yield bad_issue
    bad_child = case("add-invalid-child-backout", "2", [], expected_code=90, abend="LGSQ", seeded=False, indexed=False)
    bad_child["menu"]["manufactured"] = "2001-02-29"
    yield bad_child
    yield case("delete-missing-vsam-backout", "3", ["Error Deleting Motor Policy"], indexed=False)
    yield case("delete-missing-policy", "3", ["Error Deleting Motor Policy"], seeded=False, indexed=False)
    yield case("update-missing-vsam-backout", "4", [""], expected_code=81, abend="LGV3", indexed=False)


def house_input(rng, program, name, length, expected, *, seed=True, indexed=True, owner=True,
                request=None, stale=False):
    request = request or REQUESTS[program][:3] + "HOU"
    row = motor_input(rng, program, name, length, expected, seeded=False, indexed=False,
                      owner=owner, request=request, old=stale)
    if owner and seed:
        row["policies"] = [[2020001, 1234567, "2025-01-01", "2027-01-01", "H",
                            "2025-01-02 03:04:05.123456", 345, "BROKER", 111, 12]]
        row["houses"] = [[2020001, "BUNGALOW", 3, 12345678, "WILLOW", "42B", "AB12CD"]]
    if indexed:
        key = "H00012345670002020001"
        data = key + "BUNGALOW".ljust(15) + "00312345678" + "AB12CD".ljust(8) + "WILLOW".ljust(9)
        row["ksdsPolicy"] = [[key, base64.b64encode(data.encode()).decode()]]
    image = bytearray(base64.b64decode(row["commarea"]))
    for offset, value, width in (
        (100, "TERRACE", 15), (115, "999", 3), (118, "87654321", 8),
        (126, "OLD RIVER HOUSE", 20), (146, "123B", 4), (150, "EC1A 1BB", 8),
    ):
        put(image, offset, value, width)
    row["commarea"] = base64.b64encode(image).decode()
    return row


def house_menu_case(rng, name, option, messages, *, index=0, length=32500, expected_code=0, abend="", **seed):
    row = house_input(rng, "LGAPOL01", name, length, {"code": expected_code, "abend": abend}, **seed)
    fields = dict(option=option, customerNumber="0001234567", policyNumber="0002020001",
                  issueDate="2026-12-04", expiryDate="2027-12-04", propertyType=f"Terrace {index}",
                  bedrooms=f"{index:03}", value=f"{99000000 + index:08}", houseName="OLD RIVER HOUSE",
                  houseNumber="123B", postcode="EC1A 1BB")
    row.update(program="LGTESTP3", menu=fields, edit={**fields, "policyNumber": "0009999999",
                                                    "houseName": "ORCHARD HOUSE"}, expectedMessages=messages)
    return row


def house_menu_cases(rng):
    operations = (("1", [""]), ("2", ["New House Policy Inserted"]),
                  ("3", ["House Policy Deleted"]), ("4", ["", "House Policy Updated"]))
    for index in range(32):
        option, messages = operations[index % 4]
        seed = option != "2"
        yield house_menu_case(rng, f"generated-{index:02}", option, messages, index=index,
                              length=(0, 1, 158, 32500)[index // 4 % 4], seed=seed, indexed=seed)
    for option in ("9", ""):
        yield house_menu_case(rng, "option-invalid" if option else "option-empty", option,
                              ["Please enter a valid option"])
    for option in ("1", "4"):
        yield house_menu_case(rng, f"missing-policy-option-{option}", option, ["No data was returned."],
                              seed=False, indexed=False)
    yield house_menu_case(rng, "add-missing-customer-blank-reply", "2", [""],
                          seed=False, indexed=False, owner=False)
    bad_issue = house_menu_case(rng, "add-invalid-date-blank-reply", "2", [""], seed=False, indexed=False)
    bad_issue["menu"]["issueDate"] = "2001-02-29"
    yield bad_issue
    bad_child = house_menu_case(rng, "add-house-child-backout", "2", [], expected_code=90, abend="LGSQ",
                                seed=False, indexed=False)
    bad_child.update(rejectHouseInsert=True, expectedHouseRows=0)
    yield bad_child
    yield house_menu_case(rng, "delete-missing-vsam-backout", "3", ["Error Deleting House Policy"], indexed=False)
    yield house_menu_case(rng, "delete-missing-policy", "3", ["Error Deleting House Policy"],
                          seed=False, indexed=False)
    yield house_menu_case(rng, "update-missing-vsam-backout", "4", [""], expected_code=81, abend="LGV3",
                          indexed=False)


def endowment_menu_case(rng, name, option, messages, *, index=0, length=32500, expected_code=0,
                        abend="", seed=True, indexed=True, owner=True, padding="seed  "):
    row = motor_input(rng, "LGAPOL01", name, length, {"code": expected_code, "abend": abend},
                      seeded=False, indexed=False, owner=owner)
    if owner and seed:
        row["policies"] = [[2020001, 1234567, "2025-01-01", "2027-01-01", "E",
                            "2025-01-02 03:04:05.123456", 345, "BROKER", 111, 12]]
        row["endowments"] = [[2020001, "Y", "N", "Y", "OLD FUND", 20, 80000, "CURRENT HOLDER", padding]]
    if indexed:
        key = "E00012345670002020001"
        data = key + "YNY" + "OLD FUND".ljust(10) + "CURRENT HOLDER".ljust(30)
        row["ksdsPolicy"] = [[key, base64.b64encode(data.encode()).decode()]]
    fields = dict(option=option, customerNumber="0001234567", policyNumber="0002020001",
                  issueDate="2026-12-04", expiryDate="2027-12-04", fundName=f"NEW FUND{index % 10}",
                  term=f"{60 + index:02}", sumAssured=f"{930000 + index:06}", withProfits="N",
                  managedFund="Y", equities="Y", lifeAssured="FUTURE HOLDER WITH A LONG NAME")
    row.update(program="LGTESTP2", menu=fields, edit={**fields, "policyNumber": "0009999999",
                                                    "fundName": "EDIT FUND"}, expectedMessages=messages)
    return row


def endowment_menu_cases(rng):
    operations = (("1", [""]), ("2", ["New Life Policy Inserted"]),
                  ("3", ["Life Policy Deleted"]), ("4", ["", "Life Policy Updated"]))
    for index in range(32):
        option, messages = operations[index % 4]
        seeded = option != "2"
        case = endowment_menu_case(rng, f"generated-{index:02}", option, messages, index=index,
                                   length=(0, 1, 152, 32500)[index // 4 % 4], seed=seeded, indexed=seeded)
        if option == "2":
            case["expectedPaddingLength"] = 2348
        yield case
    yield endowment_menu_case(rng, "option-invalid", "9", ["Please enter a valid option"])
    yield endowment_menu_case(rng, "inquiry-null-padding", "1", [""], padding=None)
    yield endowment_menu_case(rng, "inquiry-missing", "1", ["No data was returned."], seed=False, indexed=False)
    yield endowment_menu_case(rng, "update-missing-inquiry", "4", ["No data was returned."],
                              seed=False, indexed=False)
    yield endowment_menu_case(rng, "add-missing-customer-blank-reply", "2", [""],
                              seed=False, indexed=False, owner=False)
    bad_date = endowment_menu_case(rng, "add-invalid-date-blank-reply", "2", [""], seed=False, indexed=False)
    bad_date["menu"]["issueDate"] = "2001-02-29"
    yield bad_date
    yield endowment_menu_case(rng, "delete-missing-vsam-backout", "3", ["Error Deleting Life Policy"], indexed=False)
    yield endowment_menu_case(rng, "update-missing-vsam-backout", "4", [""], expected_code=81, abend="LGV3",
                              indexed=False)
    yield endowment_menu_case(rng, "inquiry-padding-host-width", "1", [""], padding="X" * 3900)
    yield endowment_menu_case(rng, "inquiry-padding-trailing-spaces", "1", [""], padding="X" + " " * 3899)


def commercial_menu_case(rng, name, option, messages, *, index=0, length=32500,
                         seed=True, indexed=True, owner=True):
    row = motor_input(rng, "LGAPOL01", name, length, 0, seeded=False, indexed=False, owner=owner)
    if owner and seed:
        row["policies"] = [[2020001, 1234567, "2025-01-01", "2027-01-01", "C",
                            "2025-01-02 03:04:05.123456", 345, "BROKER", 111, 12]]
        row["commercials"] = [[2020001, "2024-01-02 03:04:05.123456", "2024-01-01", "2028-01-01", "OLD STREET",
                               "AB12CD", "+51.123456", "-00.654321", "OLD COMPANY", "OFFICE",
                               1, 500, 2, 600, 3, 700, 4, 800, 3, "NONE"]]
    if indexed:
        key = "C00012345670002020001"
        data = key + "AB12CD".ljust(8) + "0003" + "OLD COMPANY".ljust(31)
        row["ksdsPolicy"] = [[key, base64.b64encode(data.encode()).decode()]]
    fields = dict(option=option, customerNumber="0001234567", policyNumber="0002020001",
                  issueDate="2026-12-04", expiryDate="2027-12-04", address=f"DAVENPORT STREET {index:03}",
                  postcode="AB12CD", latitude="+52.000000", longitude="-03.000000", insuredCustomer="NEXT COMPANY",
                  propertyType="WAREHOUSE", firePeril="0005", firePremium="10800000", crimePeril="0006",
                  crimePremium="12000000", floodPeril="0007", floodPremium="14000000", weatherPeril="0008",
                  weatherPremium="16000000", status="0001", rejectionReason="REVIEW COMPLETE")
    row.update(program="LGTESTP4", menu=fields, expectedMessages=messages)
    return row


def commercial_menu_cases(rng):
    operations = (("1", [""]), ("2", ["New Commercial Policy Inserted"]),
                  ("3", ["Commercial Policy Deleted"]), ("4", ["Please enter a valid option"]))
    for index in range(32):
        option, messages = operations[index % 4]
        seeded = option != "2"
        case = commercial_menu_case(rng, f"generated-{index:02}", option, messages, index=index,
                                    length=(0, 1, 1202, 32500)[index // 4 % 4], seed=seeded, indexed=seeded)
        if option == "1":
            mode = (index // 4) % 4
            if mode in (1, 3):
                case["menu"]["customerNumber"] = "0000000000"
            if mode in (2, 3):
                case["menu"]["policyNumber"] = "0000000000"
        yield case
    yield commercial_menu_case(rng, "option-empty", "", ["Please enter a valid option"])
    yield commercial_menu_case(rng, "both-keys-miss", "1", ["No data was returned."], seed=False, indexed=False)
    no_keys = commercial_menu_case(rng, "no-criteria", "1", ["No data was returned."])
    no_keys["menu"].update(customerNumber="", policyNumber="0000000000", postcode="00000000")
    yield no_keys
    for by_postcode in (False, True):
        route = "postcode" if by_postcode else "customer"
        empty = commercial_menu_case(rng, f"{route}-scan-empty", "1", [""], seed=False, indexed=False)
        empty["menu"]["policyNumber"] = ""
        if by_postcode:
            empty["menu"]["customerNumber"] = ""
        yield empty
        limit = commercial_menu_case(rng, f"{route}-scan-25-rows", "1", [""])
        limit["menu"].update(empty["menu"])
        for count in range(1, 25):
            policy = [2020001 + count, *limit["policies"][0][1:]]
            child = [2020001 + count, *limit["commercials"][0][1:]]
            limit["policies"].append(policy)
            limit["commercials"].append(child)
        limit["expectedReplyPolicy"] = "0002020025" if by_postcode else "0002020021"
        yield limit
    yield commercial_menu_case(rng, "add-missing-customer", "2", ["Customer does not exist"],
                               seed=False, indexed=False, owner=False)
    bad_date = commercial_menu_case(rng, "add-invalid-date", "2", ["Error Adding Commercial Policy"],
                                    seed=False, indexed=False)
    bad_date["menu"]["issueDate"] = "2001-02-29"
    yield bad_date
    yield commercial_menu_case(rng, "delete-missing-vsam-backout", "3", ["Error Deleting Commercial Policy"],
                               indexed=False)


def policy_cases(program, rng):
    for index in range(24):
        options = {"seeded": program != "LGAPOL01", "indexed": program != "LGAPOL01"}
        yield motor_input(rng, program, f"generated-{index:02}", rng.randint(170, 32500), 0, **options)
    yield motor_input(rng, program, "no-commarea", 0, None, seeded=False, indexed=False)
    if program == "LGAPOL01":
        yield motor_input(rng, program, "short-header", 27, 98, seeded=False, indexed=False)
        yield motor_input(rng, program, "missing-customer", 32500, 70, seeded=False, indexed=False, owner=False)
        yield motor_input(rng, program, "child-insert-backout", 32500,
                          {"code": 90, "abend": "LGSQ"}, seeded=False, indexed=False, invalid=True)
        yield motor_input(rng, program, "bad-request", 32500, 99, seeded=False, indexed=False, request="01AXXX")
    elif program == "LGIPOL01":
        yield motor_input(rng, program, "no-row", 32500, 1, seeded=False, indexed=False)
        yield motor_input(rng, program, "lowercase-inquiry", 32500, 0, request="01imot")
        yield motor_input(rng, program, "bad-request", 32500, 99, request="01IXXX")
    elif program == "LGUPOL01":
        yield motor_input(rng, program, "short-motor", 164, 98)
        yield motor_input(rng, program, "stale-updates-vsam-only", 32500, 0, old=True)
        yield motor_input(rng, program, "missing-vsam-backout", 32500,
                          {"code": 81, "abend": "LGV3"}, indexed=False)
    elif program == "LGDPOL01":
        yield motor_input(rng, program, "short-header", 27, 98)
        yield motor_input(rng, program, "lowercase-delete", 32500, 0, request="01dmot")
        yield motor_input(rng, program, "missing-vsam", 32500, 81, indexed=False)
        yield motor_input(rng, program, "missing-both", 32500, 81, seeded=False, indexed=False)
        yield motor_input(rng, program, "bad-request", 32500, 99, request="01DXXX")


def statistics_cases(rng):
    aliases = (("02ACUS", "01ACUS"), ("02ICOM", "01ICOM"), ("03ICOM", "01ICOM"),
               ("05ICOM", "01ICOM"), ("01IMOT", "01IMOT"), ("OTHER ", "OTHER "))

    def case(name, area_request, area_code, length, selected, code="00", **options):
        seed = options.pop("seed", True)
        prior = options.get("startQueue", [])
        frozen = "2024-02-29T03:04:05.123456"
        key = f"GENA{selected}{code}    "
        row = fixture(name, rng, 0, length, [], int(area_code), "LGASTAT1", request=area_request,
                      clock=frozen, counters=[[key, 7]] if seed else [], **options)
        image = bytearray(base64.b64decode(row["commarea"]))
        put(image, 6, area_code, 2)
        row["commarea"] = base64.b64encode(image).decode()
        count = length > 0 or options.get("eventCode") is not None
        if not prior and count and not options.get("startReadError", False):
            prior = [[1, "29022024  030405"]]
        row["expectedStats"] = {
            "GENACOUNT": [[key, str(7 + int(count and options.get("counterAvailable", True)))]] if seed else [],
            "GENASTRT": [[str(item), text] for item, text in prior],
        }
        return row

    for index in range(24):
        request, canonical = aliases[index % len(aliases)]
        status = "00" if index % 2 else "01"
        if index % 4 < 2:
            yield case(f"generated-{index:02}", "01UCUS", "77", 0, canonical,
                       "00" if status == "00" else "99", eventRequest=request, eventCode=status)
        else:
            yield case(f"generated-{index:02}", request, status, 1 + index, canonical,
                       "00" if status == "00" else "99")
    yield case("no-area-or-return-container", "01UCUS", "00", 0, "01UCUS")
    yield case("first-event-container-only", "01UCUS", "00", 90, "01UCUS", eventRequest="01ACUS")
    yield case("second-event-container-only", "01UCUS", "00", 0, "      ", eventCode="00")
    yield case("event-spaces-code", "01UCUS", "00", 0, "01ACUS", "99", eventRequest="01ACUS", eventCode="  ")
    yield case("counter-pool-unavailable", "01UCUS", "00", 90, "01UCUS", counterAvailable=False)
    yield case("undefined-counter", "01UCUS", "00", 90, "01UCUS", seed=False)
    yield case("queue-already-started", "01UCUS", "00", 90, "01UCUS", startQueue=[[1, "06052010  001234"]])
    yield case("queue-other-read-error", "01UCUS", "00", 90, "01UCUS", startReadError=True)


def customer_lookup_cases(rng):
    def low(value):
        return f"LOW CUSTOMER={value:010d}"

    def high(value):
        return f"HIGH CUSTOMER={value:010d}"

    def case(name, *, low_value=None, high_value=None, fraction=5000, keys=(), link="", start="", control=None):
        if control is None:
            control = [[1, "**** GENAPP CNTL    "]] if low_value is not None or high_value is not None else []
            for value, make in ((low_value, low), (high_value, high)):
                if value is not None:
                    control.append([len(control) + 1, make(value)])
        lo = low_value if low_value is not None else 1000001
        hi = high_value if high_value is not None else 1000001
        guess = abs((10000 * lo + fraction * (hi - lo)) // 10000) % 100000000
        observed = min((key for key in keys if key >= guess), default=guess)
        row = fixture(name, rng, 0, 84, [], 77, "LGICVS01", request="      ",
                      customerControl=control, sampleFraction=fraction, invokingProgram=link, startCode=start)
        row["ksdsCustomer"] = [[f"{key:010d}", base64.b64encode((f"{key:010d}" + " " * 215).encode()).decode()]
                               for key in keys]
        row["expectedLookup"] = high(observed)
        row["linkedLookup"] = bool(link or start.startswith("D"))
        expected_control = [*control]
        if not expected_control:
            expected_control.append([1, "**** GENAPP CNTL    "])
        if low_value is None:
            expected_control.append([len(expected_control) + 1, low(lo)])
        if high_value is None:
            expected_control.append([len(expected_control) + 1, high(hi)])
        row["expectedControl"] = [[str(number), text] for number, text in expected_control]
        return row

    for index in range(24):
        shift = rng.randrange(1000)
        lo = 1200000 + shift
        yield case(f"generated-{index:02}", low_value=lo, high_value=lo + 300, fraction=rng.randrange(10000),
                   keys=[lo, lo + 150, lo + 250, lo + 400], link="CALLER" if index % 2 else "")
    yield case("default-missing-queue", start="D")
    yield case("missing-low-appends-default", high_value=1000101, keys=[1000099], link="CALLER")
    yield case("missing-high-appends-default", low_value=1000000, keys=[1000001])
    yield case("range-descending", low_value=1200100, high_value=1200000, fraction=12, link="CALLER")
    yield case("eight-digit-truncation", low_value=9901234567, high_value=9901234567, start="D")
    yield case("item-one-ignored", control=[[1, low(900)]], link="CALLER")
    yield case("last-matching-record-wins", low_value=14, high_value=18, link="CALLER",
               control=[[1, "HEADER"], [2, low(2)], [3, high(20)], [4, high(18)], [5, low(14)]])
    yield case("no-exact-or-greater-key", low_value=100, high_value=100, keys=[1, 22, 99])


def policy_lookup_cases(rng):
    def case(name, product, customer, rows, *, linked=False, short=False):
        prefix = f"{product}{customer:010d}"
        records = sorted(f"{kind}{cust:010d}{policy:010d}" for kind, cust, policy in rows)
        hit = next((record for record in records if record >= prefix), "")
        result = f"Policy Key={hit}" if hit.startswith(product) else "Policy Bad=X00000000130000000013"
        row = fixture(name, rng, 0, 90, [], 77, "LGIPVS01", request="      ",
                      invokingProgram="CALLER" if linked else "",
                      partialPolicyKey=f"{product}{customer}" if short else prefix)
        image = bytearray(base64.b64decode(row["commarea"]))
        put(image, 0, prefix, 11)
        row["commarea"] = base64.b64encode(image).decode()
        row["ksdsPolicy"] = [[key, base64.b64encode((key + " " * 43).encode()).decode()] for key in records]
        row["linkedLookup"] = linked
        row["expectedLookup"] = result if linked else result.ljust(80)
        row["lookupWidth"] = 90
        return row

    for index in range(24):
        product = "CEHM"[index % 4]
        customer = rng.randrange(1000000, 2000000)
        rows = [(product, customer - 1, 15), (product, customer + index % 2, 27), (product, customer + 6, 11)]
        yield case(f"generated-{index:02}", product, customer, rows, linked=index % 3 == 0, short=index % 3 == 2)
    yield case("terminal-one-digit-customer", "M", 2, [("M", 2, 9)], short=True)
    yield case("terminal-key-sort", "H", 2, [("H", 8, 1), ("H", 7, 10), ("H", 7, 9)], short=True)
    yield case("linked-prefix-first-policy", "E", 5, [("E", 5, 13), ("E", 5, 2)], linked=True)
    yield case("type-mismatch-after-end-of-type", "C", 55, [("C", 54, 12), ("M", 4, 9)])
    yield case("empty-file", "M", 9, [], linked=True)
    yield case("all-keys-below-threshold", "M", 200, [("M", 199, 9)])
    yield case("unknown-type", "Z", 10, [("M", 10, 9)], linked=True)
    yield case("customer-ten-digit-key", "H", 1234567890, [("H", 1234567890, 3)], linked=True)


def setup_cases(rng):
    spec = json.loads((ROOT / "specs/LGSETUP.json").read_text())
    keys = [key.ljust(16) for key in spec["persistence"][0]["key"].split(", ")]

    def case(name, last=None, seed=True, available=True):
        row = fixture(name, rng, 0, 0, [], 77, "LGSETUP", request="      ",
                      counterAvailable=available)
        if last is not None:
            row["lastCustomer"] = last
        number = 11 if last is None else int(last) % 100000000
        if seed:
            row.update(startQueue=[[1, "04122026  120000"]], statQueue=[[1, "123"]],
                       errorQueue=[[1, "previous error"]], customerControl=[[1, "old record"]],
                       counters=[[keys[0], 321], [keys[7], 42], ["UNRELATED".ljust(16), 7]])
        if available:
            counters = [[key, str(number if key == keys[0] else 0)] for key in keys]
            if seed:
                counters.append(["UNRELATED".ljust(16), "7"])
        else:
            counters = [[key, str(value)] for key, value in row.get("counters", [])]
        high = f"HIGH CUSTOMER={number:010d}"
        row["expectedSetup"] = {
            "GENACOUNT": sorted(counters),
            "GENASTRT": [], "GENAERRS": [], "GENASTAT": [],
            "GENACNTL": [["1", "**** GENAPP CNTL    "], ["2", "LOW CUSTOMER=0000000001"], ["3", high]],
            "lookup": high,
        }
        return row

    for index in range(24):
        yield case(f"generated-{index:02}", str(rng.randrange(99999999)), seed=index % 2 == 0)
    yield case("no-argument-empty-state", seed=False)
    yield case("no-argument-existing-state")
    yield case("counter-pool-unavailable", "42", available=False)
    yield case("counter-pool-unavailable-empty-state", available=False, seed=False)
    yield case("zero-input", "0")
    yield case("leading-zero-input", "00000042")
    yield case("eight-digit-receiver", "9876543210")
    yield case("upper-eight-digit-input", "99999999")


def diagnostic_cases(rng):
    def case(name, data, *, linked=False, system="SY01", seeded=False, available=True, extent=None):
        length = len(data) if extent is None else extent
        row = fixture(name, rng, 0, length, [], 77, "LGSTSQ", request="      ",
                      invokingProgram="CALLER" if linked else "", diagnosticPayload=data,
                      systemId=system, diagnosticQueueAvailable=available)
        if linked:
            image = bytearray(base64.b64decode(row["commarea"]))
            put(image, 0, data, 90)
            row["commarea"] = base64.b64encode(image).decode()
        queue = "GENAERRS"
        if data.startswith("Q="):
            queue = "GENA" + data[2:6]
            data = data[7:]
            length -= 7
        record = system[:4].ljust(4) + " " + data.ljust(length)[:length]
        diagnostics = []
        errors = []
        if seeded:
            row["diagnosticQueues"] = [["TD:CSMT", 1, "old log"], ["TS:GENATEST", 1, "old alternate"]]
            diagnostics = [["TD:CSMT".ljust(11), "1", "old log"], ["TS:GENATEST", "1", "old alternate"]]
            row["errorQueue"] = [[1, "prior error"]]
            errors = [["1", "prior error"]]
        diagnostics.append(["TD:CSMT".ljust(11), "2" if seeded else "1", record])
        if available:
            if queue == "GENAERRS":
                errors.append(["2" if seeded else "1", record])
            else:
                diagnostics.append([f"TS:{queue}", "2" if seeded and queue == "GENATEST" else "1", record])
        row["expectedDiagnostic"] = {
            "CICS_DIAGNOSTICS": sorted(diagnostics),
            "GENAERRS": errors,
            "lookup": None if linked else " ",
        }
        return row

    for index in range(24):
        header = "Q=TEST " if index % 2 else ""
        yield case(f"generated-{index:02}", f"{header}MSG {index:02} WITH TRAILING   ",
                   linked=index % 3 == 0, seeded=index % 4 == 0)
    yield case("empty-terminal", "")
    yield case("linked-zero-length", "", linked=True)
    yield case("maximum-linked-length", "A" * 90, linked=True)
    yield case("maximum-terminal-data", "B" * 74)
    yield case("override-empty-body", "Q=STAT ")
    yield case("queue-nospace", "Q=TEST BODY ", available=False, seeded=True)
    yield case("default-nospace", "BODY  ", available=False)
    yield case("short-system-id-and-linked-length", "MESSAGE WITH LONG TAIL", linked=True, system="X", extent=7)


def monitor_cases(rng):
    records = [line.split("\t") for line in (ROOT / "app/GENA-monitor.tsv").read_text().splitlines()
               if line and not line.startswith("#")]
    keys = [record[0] for record in records]
    queues = [record[1] for record in records if record[1] != "-"]
    queues.extend(f"GENAX0{index}V" for index in range(5))

    def case(name, *, counters=(), previous=(), clock="2026-12-04T12:00:30"):
        row = fixture(name, rng, 0, 0, [], 77, "LGWEBST5", request="      ", clock=clock,
                      counters=list(counters), metricQueues=list(previous))
        row["expectedMetricItemCount"] = 2 + len(queues) * 3
        return row

    for index in range(24):
        previous = [["GENA000V", 1, "115932"]]
        previous.extend([queue, 1, f"{rng.randrange(10000):09d}"] for queue in queues if rng.randrange(3))
        counters = [(key, rng.randrange(10000)) for key in keys if rng.randrange(4)]
        yield case(f"generated-{index:02}", counters=counters, previous=previous)
    yield case("first-refresh-empty")
    zero = case("all-configured-zero", counters=[(key, 0) for key in keys])
    zero["expectedMetrics"] = {"GENAX0" + str(index) + "V": "000000000" for index in range(5)}
    yield zero
    one = case("all-one-counts", counters=[(key, 1) for key in keys])
    one["expectedMetrics"] = {f"GENAX0{index}V": f"{count:09d}"
                              for index, count in enumerate((17, 5, 5, 3, 4))}
    yield one
    midnight = case("interval-crosses-midnight", previous=[["GENA000V", 1, "235950"]],
                    clock="2026-12-04T00:00:10")
    midnight["expectedInterval"] = "086380"
    yield midnight
    yield case("missing-counter-retains-previous", counters=[(keys[0], 51), (keys[2], 6)],
               previous=[["GENA100V", 1, "000000060"]])
    yield case("missing-queue-retains-working-delta", counters=[(keys[0], 20), (keys[1], 3)])
    yield case("category-receiver-width", counters=[(key, 99999998) for key in keys])
    equal = case("interval-zero", previous=[["GENA000V", 1, "120030"]])
    equal["expectedInterval"] = "000000"
    yield equal


def cases(program):
    rng = random.Random(20261204)
    if program == "LGICUS01":
        return inquiry_cases()
    if program == "LGACUS01":
        return customer_add_cases(rng)
    if program in CUSTOMER_UPDATE:
        return customer_update_cases(program, rng)
    if program == "LGTESTC1":
        return customer_menu_cases(rng)
    if program == "LGTESTP1":
        return motor_menu_cases(rng)
    if program == "LGTESTP3":
        return house_menu_cases(rng)
    if program == "LGTESTP2":
        return endowment_menu_cases(rng)
    if program == "LGTESTP4":
        return commercial_menu_cases(rng)
    if program == "LGASTAT1":
        return statistics_cases(rng)
    if program == "LGICVS01":
        return customer_lookup_cases(rng)
    if program == "LGIPVS01":
        return policy_lookup_cases(rng)
    if program == "LGSETUP":
        return setup_cases(rng)
    if program == "LGSTSQ":
        return diagnostic_cases(rng)
    if program == "LGWEBST5":
        return monitor_cases(rng)
    return policy_cases(program, rng)


def lifecycle_case():
    rng = random.Random(20261204)
    customer = customer_input(rng, "01-customer-add", 32500, "1980-02-29", 1, 0)
    inquire = fixture("02-customer-inquiry", rng, 0, 32500, [], 0, customerFrom=0)
    add = motor_input(rng, "LGAPOL01", "03-motor-add", 32500, 0, seeded=False, indexed=False)
    add["customerFrom"] = 0
    inquiry = motor_input(rng, "LGIPOL01", "04-motor-inquiry", 32500, 0, seeded=False, indexed=False)
    inquiry.update(customerFrom=0, policyFrom=2)
    update = motor_input(rng, "LGUPOL01", "05-motor-update", 32500, 0, seeded=False, indexed=False)
    update.update(customerFrom=0, policyFrom=2, revisionFrom=3, clock="2026-12-04T12:01:00.123456")
    after_update = motor_input(rng, "LGIPOL01", "06-updated-inquiry", 32500, 0, seeded=False, indexed=False)
    after_update.update(customerFrom=0, policyFrom=2)
    delete = motor_input(rng, "LGDPOL01", "07-motor-delete", 32500, 0, seeded=False, indexed=False)
    delete.update(customerFrom=0, policyFrom=2)
    missing = motor_input(rng, "LGIPOL01", "08-deleted-inquiry", 32500, 1, seeded=False, indexed=False)
    missing.update(customerFrom=0, policyFrom=2)
    return {"case": "motor-lifecycle", "steps": [customer, inquire, add, inquiry, update, after_update, delete, missing]}


def menu_lifecycle(product):
    rng = random.Random(20261204)
    customer = customer_input(rng, "01-customer-add", 32500, "1980-02-29", 1, 0)
    inquire = fixture("02-customer-inquiry", rng, 0, 32500, [], 0, customerFrom=0)
    case = house_menu_case if product == "house" else endowment_menu_case
    title = "House" if product == "house" else "Life"
    operations = (
        (f"03-{product}-add", "2", [f"New {title} Policy Inserted"]),
        (f"04-{product}-inquiry", "1", [""]),
        (f"05-{product}-update", "4", ["", f"{title} Policy Updated"]),
        ("06-updated-inquiry", "1", [""]),
        (f"07-{product}-delete", "3", [f"{title} Policy Deleted"]),
        ("08-deleted-inquiry", "1", ["No data was returned."]),
    )
    steps = [customer, inquire]
    for index, (name, option, messages) in enumerate(operations):
        step = case(rng, name, option, messages, seed=False, indexed=False)
        step["customerFrom"] = 0
        if index:
            step["policyFrom"] = 2
        if index == 2:
            step["clock"] = "2026-12-04T12:01:00.123456"
        if product == "house":
            step["expectedHouseRows"] = int(index < 4)
            if index in (2, 3):
                step["expectedHouseName"] = "ORCHARD HOUSE"
        elif index < 4:
            step["expectedPaddingLength"] = 2348
            if index in (2, 3):
                step["expectedEndowmentFund"] = "EDIT FUND"
        steps.append(step)
    return {"case": f"{product}-lifecycle", "steps": steps}


def commercial_lifecycle():
    rng = random.Random(20261204)
    customer = customer_input(rng, "01-customer-add", 32500, "1980-02-29", 1, 0)
    inquire = fixture("02-customer-inquiry", rng, 0, 32500, [], 0, customerFrom=0)
    operations = (
        ("03-commercial-add", "2", ["New Commercial Policy Inserted"]),
        ("04-commercial-both-keys", "1", [""]),
        ("05-commercial-policy-only", "1", [""]),
        ("06-commercial-postcode", "1", [""]),
        ("07-commercial-delete", "3", ["Commercial Policy Deleted"]),
        ("08-deleted-inquiry", "1", ["No data was returned."]),
    )
    steps = [customer, inquire]
    for index, (name, option, messages) in enumerate(operations):
        step = commercial_menu_case(rng, name, option, messages, seed=False, indexed=False)
        step["expectedCommercialRows"] = int(index < 4)
        if index not in (2, 3):
            step["customerFrom"] = 0
        else:
            step["menu"]["customerNumber"] = ""
        if index == 3:
            step["menu"]["policyNumber"] = ""
        elif index:
            step["policyFrom"] = 2
        steps.append(step)
    return {"case": "commercial-lifecycle", "steps": steps}


def describe_lifecycle(case, legacy, candidate):
    reports = []
    for index, (step, left, right) in enumerate(zip(case["steps"], legacy["steps"], candidate["steps"], strict=True)):
        report = describe(step, left, right)
        report["facts"]["linkedFrom"] = {key: step[key] for key in ("customerFrom", "policyFrom", "revisionFrom")
                                          if key in step}
        report["facts"]["step"] = index + 1
        reports.append(report)
    return reports


def run(build, cls, fixtures):
    classpath = (WORK / build / "classpath").read_text().strip()
    data = "".join(json.dumps(case, separators=(",", ":")) + "\n" for case in fixtures)
    proc = subprocess.run(
        [JAVA, f"-Djava.io.tmpdir={WORK}", "-cp", classpath, cls], cwd=ROOT, input=data,
        text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=120,
    )
    (WORK / f"{build}-run.log").write_text(proc.stdout)
    if proc.returncode != 0:
        raise RuntimeError(f"{cls} failed (exit {proc.returncode}), see {build}-run.log")
    results = [json.loads(line.removeprefix("@RESULT ")) for line in proc.stdout.splitlines()
               if line.startswith("@RESULT ")]
    if len(results) != len(fixtures):
        raise RuntimeError(f"{cls} returned {len(results)} results for {len(fixtures)} cases")
    return results


def digest(data):
    return hashlib.sha256(data).hexdigest()


def describe(case, legacy, spp):
    facts = {"program": case["program"], "length": case["length"],
             "inputSha256": digest(base64.b64decode(case["commarea"])),
             "customerSeedCount": len(case["customers"])}
    left, right = (base64.b64decode(result["commarea"]) for result in (legacy, spp))
    difference = {}
    if left != right:
        offset = next((i for i, (a, b) in enumerate(zip(left, right)) if a != b), min(len(left), len(right)))
        difference["commarea"] = {
            "offset": offset, "legacy": left[offset:offset + 12].hex(), "spp": right[offset:offset + 12].hex(),
        }
    for key in legacy.keys() | spp.keys():
        if key != "commarea" and legacy.get(key) != spp.get(key):
            difference[key] = {"legacy": legacy.get(key), "spp": spp.get(key)}
    expected = case["expected"]
    if "expectedLookup" in case:
        record = case["expectedLookup"].encode()
        original = base64.b64decode(case["commarea"])
        if case["linkedLookup"]:
            width = case.get("lookupWidth", 84)
            valid = left == record.ljust(width) + original[width:]
        else:
            valid = left == original and legacy.get("lookup") == record.decode()
        if not valid or legacy.get("GENACNTL") != case.get("expectedControl") or legacy["abend"]:
            difference["lookupExpectation"] = {
                "expected": case["expectedLookup"], "control": legacy.get("GENACNTL"),
            }
    elif expected is None:
        if legacy["abend"] != "LGCA" or left != base64.b64decode(case["commarea"]):
            difference["fixtureExpectation"] = {"legacy": {"abend": legacy["abend"]},
                                                "expected": "LGCA and unchanged COMMAREA"}
    elif "expectedDiagnostic" not in case:
        outcome = expected if isinstance(expected, dict) else {"code": expected, "abend": ""}
        if left[6:8] != f"{outcome['code']:02}".encode() or legacy["abend"] != outcome["abend"]:
            difference["fixtureExpectation"] = {"legacy": {"code": left[6:8].decode(), "abend": legacy["abend"]},
                                                "expected": outcome}
    if case["case"] == "stale-updates-vsam-only":
        initial_policy, initial_motor = case["policies"][0], case["motors"][0]
        if (legacy["POLICY"][0] != list(map(str, [
                *initial_policy[:7], initial_policy[7].ljust(10), *initial_policy[8:]]))
                or legacy["MOTOR"][0] != list(map(str, [
                    initial_motor[0], initial_motor[1].ljust(15), initial_motor[2].ljust(15),
                    initial_motor[3], initial_motor[4].ljust(7), initial_motor[5].ljust(8), *initial_motor[6:]]))
                or legacy["KSDSPOLY"][0][1] == case["ksdsPolicy"][0][1]):
            difference["sourceDefectExpectation"] = {"expected": "Db2 stays unchanged and VSAM changes"}
    if case["program"] in CUSTOMER_UPDATE:
        image = base64.b64decode(case["commarea"])
        customer = case["customers"]
        if customer:
            offsets = (18, 28, 48, 58, 78, 82, 113, 93, 133)
            widths = (10, 20, 10, 20, 4, 8, 20, 20, 100)
            contact = [image[start:start + width].decode() for start, width in zip(offsets, widths, strict=True)]
            if not case["writeCustomer"]:
                contact = [value.ljust(width) for value, width in zip(customer[0][1:], widths, strict=True)]
            customer = [[str(customer[0][0]), *contact]]
        mirror = case.get("ksdsCustomer", [])
        if mirror:
            record = left[8:233] if case["writeVsam"] else base64.b64decode(mirror[0][1])
            mirror = [[mirror[0][0], base64.b64encode(record).decode()]]
        if legacy["CUSTOMER"] != customer or legacy["KSDSCUST"] != mirror:
            difference["customerWriteExpectation"] = {
                "expected": {"customer": case["writeCustomer"], "ksdscust": case["writeVsam"]},
            }
    if "expectedDiagnostic" in case:
        actual = {key: legacy.get(key) for key in case["expectedDiagnostic"]}
        if actual != case["expectedDiagnostic"] or left != base64.b64decode(case["commarea"]):
            difference["diagnosticExpectation"] = {"expected": case["expectedDiagnostic"], "legacy": actual}
    elif "expectedSetup" in case:
        actual = {key: legacy[key] for key in case["expectedSetup"]}
        if actual != case["expectedSetup"] or left != base64.b64decode(case["commarea"]):
            difference["setupExpectation"] = {"expected": case["expectedSetup"], "legacy": actual}
    if "expectedMetricItemCount" in case:
        items = {(key, item): record for key, item, record in legacy["GENAMETRIC"]}
        expected = {("GENA000V", "2"): case["expectedInterval"]} if "expectedInterval" in case else {}
        expected.update({(key, "1"): value for key, value in case.get("expectedMetrics", {}).items()})
        if (len(items) != case["expectedMetricItemCount"] or legacy["GENAREFRESH"] != [["SSST", "60"]]
                or any(items.get(key) != record for key, record in expected.items())
                or left != base64.b64decode(case["commarea"])):
            difference["monitorExpectation"] = {"expectedItemCount": case["expectedMetricItemCount"],
                                                 "actualItemCount": len(items)}
    if "expectedStats" in case:
        actual = {key: legacy[key] for key in case["expectedStats"]}
        if actual != case["expectedStats"] or left != base64.b64decode(case["commarea"]):
            difference["statisticsExpectation"] = {"expected": case["expectedStats"], "legacy": actual}
    if "expectedReplyPolicy" in case and [reply["policyNumber"] for reply in legacy["menu"]] != [case["expectedReplyPolicy"]]:
        difference["commercialScanExpectation"] = {"expected": case["expectedReplyPolicy"]}
    if "expectedCommercialRows" in case and len(legacy["COMMERCIAL"]) != case["expectedCommercialRows"]:
        difference["commercialStateExpectation"] = {"expectedRows": case["expectedCommercialRows"]}
    if "expectedPaddingLength" in case:
        actual = [len(row[-1]) for row in legacy["ENDOWMENT"]]
        if actual != [case["expectedPaddingLength"]]:
            difference["paddingLengthExpectation"] = {"expected": case["expectedPaddingLength"], "legacy": actual}
    if "expectedEndowmentFund" in case and [row[4].rstrip() for row in legacy["ENDOWMENT"]] != [case["expectedEndowmentFund"]]:
        difference["fundExpectation"] = {"expected": case["expectedEndowmentFund"], "legacy": legacy["ENDOWMENT"]}
    if "expectedHouseRows" in case and len(legacy["HOUSE"]) != case["expectedHouseRows"]:
        difference["houseStateExpectation"] = {"expectedRows": case["expectedHouseRows"], "legacy": legacy["HOUSE"]}
    if "expectedHouseName" in case and [row[4].rstrip() for row in legacy["HOUSE"]] != [case["expectedHouseName"]]:
        difference["houseUpdateExpectation"] = {"expectedName": case["expectedHouseName"], "legacy": legacy["HOUSE"]}
    if case["program"] in MENUS:
        messages = [reply["message"] for reply in legacy["menu"]]
        if messages != case["expectedMessages"]:
            difference["messageExpectation"] = {"legacy": messages, "expected": case["expectedMessages"]}
        facts.update(option=case["menu"]["option"], responseCount=len(case["expectedMessages"]))
    observations = []
    for result, area in ((legacy, left), (spp, right)):
        db = {key: value for key, value in result.items() if key not in ("commarea", "abend", "menu", "lookup")}
        if not case.get("observeHouse") and case["program"] != "LGTESTP3" and not db["HOUSE"]:
            db.pop("HOUSE")
        if case["program"] != "LGTESTP2" and not db["ENDOWMENT"]:
            db.pop("ENDOWMENT")
        if case["program"] != "LGTESTP4" and not db["COMMERCIAL"]:
            db.pop("COMMERCIAL")
        observations.append({
            "sha256": digest(area), "bytes": len(area), "returnCode": area[6:8].decode(),
            "abend": result["abend"], "dbSha256": digest(json.dumps(db, sort_keys=True).encode()),
            "rowCounts": {key: len(value) for key, value in db.items()},
        })
        if "lookup" in result:
            observations[-1]["lookup"] = result["lookup"]
        if "menu" in result:
            observations[-1].update(
                menuSha256=digest(json.dumps(result["menu"], sort_keys=True).encode()),
                messages=[reply["message"] for reply in result["menu"]],
            )
    return {"case": case["case"], "facts": facts, "legacy": observations[0],
            "spp": observations[1], "differences": difference}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--program", choices=PROGRAMS, default="LGICUS01")
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--case", help="run one named case")
    parser.add_argument("--lifecycle", nargs="?", const="motor", choices=("motor", "house", "endowment", "commercial"))
    args = parser.parse_args()
    lifecycle = {"motor": lifecycle_case, "commercial": commercial_lifecycle}
    fixtures = ([(lifecycle[args.lifecycle]() if args.lifecycle in lifecycle else menu_lifecycle(args.lifecycle))] if args.lifecycle else
                [case for case in cases(args.program) if not args.case or case["case"] == args.case])
    if not fixtures:
        parser.error("unknown case")
    oracle = run("oracle-compiled", "pilot.oracle.OracleRunner", fixtures)
    candidate = run("spp-generated", "pilot.spp.CandidateRunner", fixtures)
    report = (describe_lifecycle(fixtures[0], oracle[0], candidate[0]) if args.lifecycle else
              [describe(*triple) for triple in zip(fixtures, oracle, candidate, strict=True)])
    args.output.write_text(json.dumps(report, indent=2, sort_keys=True) + "\n")
    failed = sum(bool(entry["differences"]) for entry in report)
    label = fixtures[0]["case"] if args.lifecycle else args.program
    print(f"{label} {len(report)} cases, {failed} differ")
    return int(failed != 0)


if __name__ == "__main__":
    raise SystemExit(main())
