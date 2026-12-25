#!/usr/bin/env python3
"""Adversarial fixture tests for assert_api_gateway_custom_domain_plan.py."""

from __future__ import annotations

import copy
import sys
import unittest
from pathlib import Path

SCRIPTS_DIR = Path(__file__).resolve().parent
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

import assert_api_gateway_custom_domain_plan as sut  # noqa: E402

RESTORE = sut.RESTORE_PROFILE
REMOVE = sut.REMOVE_PROFILE
REOPEN = "spec-a-9.14-reopen-ingress"
CLOSE = "spec-a-9.14-close-ingress"
DOMAIN_ADDR = sut.CUSTOM_DOMAIN_ADDR
GATEWAY_ADDR = sut.GATEWAY_ADDR
HOSTNAME = sut.EXPECTED_HOSTNAME
GATEWAY_ID = (
    "/subscriptions/11111111-1111-1111-1111-111111111111/resourceGroups/wealth-azure-prod-rg/providers/"
    "Microsoft.App/containerApps/api-gateway"
)
SECRET = "never-print-this-secret-value"
EXTERNAL_INGRESS = [{
    "external_enabled": True,
    "target_port": 8080,
    "transport": "auto",
    "traffic_weight": [{"percentage": 100, "latest_revision": True}],
}]


def _domain_rc(*, actions, before=None, after=None):
    return {
        "address": DOMAIN_ADDR,
        "type": "azurerm_container_app_custom_domain",
        "change": {"actions": list(actions), "before": before, "after": after},
    }


def _restore_create(**overrides):
    after = {
        "name": HOSTNAME,
        "container_app_id": GATEWAY_ID,
        **overrides,
    }
    return {"resource_changes": [_domain_rc(actions=["create"], after=after)]}


def _remove_delete(**overrides):
    before = {
        "name": HOSTNAME,
        "container_app_id": GATEWAY_ID,
        **overrides,
    }
    return {"resource_changes": [_domain_rc(actions=["delete"], before=before)]}


def _gateway_side(*, ingress):
    return {
        "identity": [{"type": "SystemAssigned"}],
        "registry": [{"server": "wealthprodacr.azurecr.io", "identity": "system"}],
        "secret": [{"name": "internal-api-key", "value": SECRET}],
        "ingress": copy.deepcopy(ingress),
        "template": [{
            "min_replicas": 0,
            "max_replicas": 3,
            "container": [{
                "name": "api-gateway",
                "image": "wealthprodacr.azurecr.io/api-gateway@sha256:" + "e5" * 32,
                "cpu": 0.5,
                "memory": "1Gi",
                "env": [{"name": "SERVICE_VERSION", "value": "18693d2defa3dcc34d1a508e03ed4a3c7e0b0f17"}],
            }],
        }],
    }


def _gateway_rc(*, before, after):
    return {
        "address": GATEWAY_ADDR,
        "type": "azurerm_container_app",
        "change": {"actions": ["update"], "before": before, "after": after},
    }


def _reopen_plan():
    return {
        "resource_changes": [
            _gateway_rc(before=_gateway_side(ingress=[]), after=_gateway_side(ingress=EXTERNAL_INGRESS))
        ]
    }


def _close_plan():
    return {
        "resource_changes": [
            _gateway_rc(before=_gateway_side(ingress=EXTERNAL_INGRESS), after=_gateway_side(ingress=[]))
        ]
    }


class AssertApiGatewayCustomDomainPlanTests(unittest.TestCase):
    def test_exact_restore_create_passes(self):
        self.assertEqual(sut.evaluate_plan(_restore_create(), RESTORE, GATEWAY_ID), [])

    def test_exact_remove_delete_passes(self):
        self.assertEqual(sut.evaluate_plan(_remove_delete(), REMOVE, GATEWAY_ID), [])

    def test_wrong_hostname_fails(self):
        plan = _restore_create()
        plan["resource_changes"][0]["change"]["after"]["name"] = "evil.example.com"
        errors = sut.evaluate_plan(plan, RESTORE, GATEWAY_ID)
        self.assertTrue(any("hostname" in e for e in errors))

    def test_wrong_app_id_fails(self):
        plan = _restore_create()
        plan["resource_changes"][0]["change"]["after"]["container_app_id"] = "wrong"
        errors = sut.evaluate_plan(plan, RESTORE, GATEWAY_ID)
        self.assertTrue(any("gateway" in e for e in errors))

    def test_explicit_uploaded_certificate_id_fails(self):
        plan = _restore_create(container_app_environment_certificate_id=SECRET)
        errors = sut.evaluate_plan(plan, RESTORE, GATEWAY_ID)
        self.assertTrue(any("certificate" in e for e in errors))
        joined = "\n".join(errors)
        self.assertNotIn(SECRET, joined)

    def test_explicit_binding_type_fails(self):
        plan = _restore_create(certificate_binding_type="SniEnabled")
        errors = sut.evaluate_plan(plan, RESTORE, GATEWAY_ID)
        self.assertTrue(any("certificate" in e for e in errors))

    def test_managed_certificate_create_fails(self):
        plan = _restore_create()
        plan["resource_changes"].append({
            "address": "azurerm_container_app_environment_managed_certificate.api_gateway",
            "change": {"actions": ["create"], "after": {}},
        })
        errors = sut.evaluate_plan(plan, RESTORE, GATEWAY_ID)
        self.assertTrue(any("certificate" in e for e in errors))

    def test_gateway_change_during_restore_fails(self):
        plan = _restore_create()
        plan["resource_changes"].append({
            "address": GATEWAY_ADDR,
            "change": {"actions": ["update"], "before": {}, "after": {}},
        })
        errors = sut.evaluate_plan(plan, RESTORE, GATEWAY_ID)
        self.assertTrue(any("scope" in e for e in errors))

    def test_extra_changed_resource_fails(self):
        plan = _restore_create()
        plan["resource_changes"].append({
            "address": "azurerm_resource_group.main",
            "change": {"actions": ["update"], "before": {}, "after": {}},
        })
        errors = sut.evaluate_plan(plan, RESTORE, GATEWAY_ID)
        self.assertTrue(any("scope" in e for e in errors))

    def test_replacement_action_fails(self):
        plan = _restore_create()
        plan["resource_changes"][0]["change"]["actions"] = ["delete", "create"]
        errors = sut.evaluate_plan(plan, RESTORE, GATEWAY_ID)
        self.assertTrue(any("action" in e for e in errors))

    def test_restore_under_standard_fails(self):
        errors = sut.evaluate_plan(_restore_create(), "standard")
        self.assertTrue(any("domain-guard" in e for e in errors))

    def test_remove_under_standard_fails(self):
        errors = sut.evaluate_plan(_remove_delete(), "standard")
        self.assertTrue(any("domain-guard" in e for e in errors))

    def _kafka_removal(self):
        """The gateway loses the three Kafka entries and nothing else."""
        after = _gateway_side(ingress=EXTERNAL_INGRESS)
        before = copy.deepcopy(after)
        for name in ("KAFKA_BOOTSTRAP_SERVERS", "KAFKA_SASL_USERNAME", "KAFKA_SASL_PASSWORD"):
            secret_name = name.lower().replace("_", "-")
            before["secret"].insert(0, {"name": secret_name, "value": SECRET})
            before["template"][0]["container"][0]["env"].append({"name": name, "secret_name": secret_name})
        return before, after

    def _standard(self, before, after, *, actions=("update",), profile="standard"):
        change = _gateway_rc(before=before, after=after)
        change["change"]["actions"] = list(actions)
        return sut.evaluate_plan({"resource_changes": [change]}, profile)

    def test_removing_only_the_gateway_kafka_login_passes_under_standard(self):
        self.assertEqual(self._standard(*self._kafka_removal()), [])

    def test_removal_passes_in_the_shape_the_provider_plans_it(self):
        """A changed set is planned anew: unset strings turn from "" into null and the order can change."""
        before, after = self._kafka_removal()
        for side in (before, after):
            side["secret"].append({"name": "redis-url", "value": SECRET})
            for secret in side["secret"]:
                secret.update(identity="", key_vault_secret_id="")
        for secret in after["secret"]:
            secret.update(identity=None, key_vault_secret_id=None)
        after["secret"].reverse()
        self.assertEqual(self._standard(before, after), [])

    def test_kafka_removal_does_not_open_any_other_door(self):
        before, after = self._kafka_removal()
        extra_env = copy.deepcopy(after)
        extra_env["template"][0]["container"][0]["env"][0]["value"] = "other"
        other_secret = copy.deepcopy(after)
        other_secret["secret"] = []
        ingress = copy.deepcopy(after)
        ingress["ingress"][0]["external_enabled"] = False
        only_two_removed = copy.deepcopy(after)
        only_two_removed["secret"].insert(0, before["secret"][0])
        new_kafka_value = copy.deepcopy(before)
        new_kafka_value["secret"][0]["value"] = "other"
        cases = {
            "another env value": self._standard(before, extra_env),
            "another secret": self._standard(before, other_secret),
            "ingress": self._standard(before, ingress),
            "one Kafka secret left": self._standard(before, only_two_removed),
            "changed Kafka value": self._standard(before, new_kafka_value),
            "added back": self._standard(after, before),
            "replacement": self._standard(before, after, actions=("delete", "create")),
            "other profile": self._standard(before, after, profile="spec-a-9.9-enable"),
            "no sides": self._standard(None, None),
            "nothing removed": self._standard(after, copy.deepcopy(after)),
        }
        for name, errors in cases.items():
            with self.subTest(name):
                self.assertIn("gateway-guard", "".join(errors))
                self.assertNotIn(SECRET, "".join(errors))

    def test_profile_typo_fails_closed(self):
        errors = sut.evaluate_plan(_restore_create(), "api-gateway-custom-domain-restor")
        self.assertTrue(any("profile" in e for e in errors))

    def test_malformed_resource_changes_fails_closed(self):
        errors = sut.evaluate_plan({"resource_changes": "nope"}, RESTORE, GATEWAY_ID)
        self.assertTrue(any("plan" in e for e in errors))

    def test_missing_resource_changes_fails_closed(self):
        errors = sut.evaluate_plan({}, RESTORE, GATEWAY_ID)
        self.assertTrue(any("plan" in e for e in errors))

    def test_secret_like_fixture_values_never_appear_in_error_text(self):
        plan = _restore_create(container_app_environment_certificate_id=SECRET)
        errors = sut.evaluate_plan(plan, RESTORE, GATEWAY_ID)
        joined = "\n".join(errors)
        self.assertTrue(errors)
        self.assertNotIn(SECRET, joined)

    def test_known_profiles_include_restore_and_remove(self):
        self.assertIn(RESTORE, sut.KNOWN_PROFILES)
        self.assertIn(REMOVE, sut.KNOWN_PROFILES)
        self.assertIn("api-gateway-timeout-rollout", sut.KNOWN_PROFILES)

    def test_timeout_profile_delegates_to_the_timeout_guard(self):
        errors = sut.evaluate_plan(
            {"resource_changes": []},
            "api-gateway-timeout-rollout",
            GATEWAY_ID,
            "{}",
            "{}",
        )
        self.assertTrue(any("trusted gateway id" in error for error in errors), errors)

    def test_valid_9_14_reopen_passes_universal_guard(self):
        self.assertEqual(sut.evaluate_plan(_reopen_plan(), REOPEN), [])

    def test_valid_9_14_close_passes_universal_guard(self):
        self.assertEqual(sut.evaluate_plan(_close_plan(), CLOSE), [])

    def test_9_14_reopen_with_custom_domain_create_fails(self):
        plan = _reopen_plan()
        plan["resource_changes"].append(_domain_rc(actions=["create"], after={"name": HOSTNAME}))
        errors = sut.evaluate_plan(plan, REOPEN)
        self.assertTrue(any("domain-guard" in e for e in errors))

    def test_9_14_close_with_custom_domain_delete_fails(self):
        plan = _close_plan()
        plan["resource_changes"].append(_domain_rc(actions=["delete"], before={"name": HOSTNAME}))
        errors = sut.evaluate_plan(plan, CLOSE)
        self.assertTrue(any("domain-guard" in e for e in errors))

    def test_9_14_reopen_with_certificate_resource_change_fails(self):
        plan = _reopen_plan()
        plan["resource_changes"].append({
            "address": "azurerm_container_app_environment_managed_certificate.api_gateway",
            "change": {"actions": ["update"], "before": {}, "after": {}},
        })
        errors = sut.evaluate_plan(plan, REOPEN)
        self.assertTrue(any("certificate" in e for e in errors))

    def test_9_14_close_with_certificate_resource_change_fails(self):
        plan = _close_plan()
        plan["resource_changes"].append({
            "address": "azurerm_container_app_environment_certificate.api_gateway",
            "change": {"actions": ["delete"], "before": {}, "after": {}},
        })
        errors = sut.evaluate_plan(plan, CLOSE)
        self.assertTrue(any("certificate" in e for e in errors))

    def test_restore_and_remove_accept_case_only_gateway_id_difference(self):
        case_variant = GATEWAY_ID.replace("/containerApps/", "/containerapps/")
        cases = (
            (RESTORE, _restore_create(), "after"),
            (REMOVE, _remove_delete(), "before"),
        )
        for profile, plan, side in cases:
            with self.subTest(profile=profile):
                plan["resource_changes"][0]["change"][side]["container_app_id"] = case_variant
                self.assertEqual(sut.evaluate_plan(plan, profile, GATEWAY_ID), [])

    def test_restore_and_remove_reject_material_gateway_id_differences(self):
        mismatches = {
            "subscription": GATEWAY_ID.replace(
                "/subscriptions/11111111-1111-1111-1111-111111111111/",
                "/subscriptions/22222222-2222-2222-2222-222222222222/",
            ),
            "resource_group": GATEWAY_ID.replace(
                "/resourceGroups/wealth-azure-prod-rg/",
                "/resourceGroups/other-rg/",
            ),
            "provider_type": GATEWAY_ID.replace("/containerApps/", "/managedEnvironments/"),
            "app_name": GATEWAY_ID.replace("/api-gateway", "/other-gateway"),
        }
        cases = (
            (RESTORE, _restore_create(), "after"),
            (REMOVE, _remove_delete(), "before"),
        )
        for profile, plan, side in cases:
            for label, mismatched_id in mismatches.items():
                with self.subTest(profile=profile, mismatch=label):
                    plan_copy = copy.deepcopy(plan)
                    plan_copy["resource_changes"][0]["change"][side]["container_app_id"] = mismatched_id
                    errors = sut.evaluate_plan(plan_copy, profile, GATEWAY_ID)
                    self.assertTrue(any("gateway" in error for error in errors))

    def test_malformed_arm_ids_fail_even_when_casefold_equal(self):
        self.assertFalse(sut._same_azure_resource_id("not-an-arm-id", "NOT-AN-ARM-ID"))
        self.assertFalse(
            sut._same_azure_resource_id(
                GATEWAY_ID + "/unexpected",
                GATEWAY_ID.upper() + "/UNEXPECTED",
            )
        )
        non_guid = GATEWAY_ID.replace(
            "11111111-1111-1111-1111-111111111111", "not-a-guid"
        )
        self.assertFalse(sut._same_azure_resource_id(non_guid, non_guid.upper()))

    def test_non_ascii_arm_id_lookalikes_are_rejected(self):
        for value in (
            GATEWAY_ID.replace("api-gateway", "ap\u0131-gateway"),
            GATEWAY_ID.replace("api-gateway", "ap\u0130-gateway"),
            GATEWAY_ID.replace("subscriptions", "\u017fubscriptions"),
        ):
            with self.subTest(value=value):
                self.assertFalse(sut._same_azure_resource_id(value, GATEWAY_ID))


if __name__ == "__main__":
    unittest.main()
