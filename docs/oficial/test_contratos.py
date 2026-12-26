"""Comprueba que el verificador detecta cambios incompatibles sin editar el contrato publicado."""
import importlib.util
import json
import unittest
from copy import deepcopy
from pathlib import Path

BASE = Path(__file__).resolve().parent
module = importlib.util.spec_from_file_location("contratos", BASE / "verificar-contratos.py")
contracts = importlib.util.module_from_spec(module)
module.loader.exec_module(contracts)

GROUPS = "/api/search-groups"
GROUP = GROUPS + "/{searchGroupId}"
PETS = "/api/pets"


class ContractTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.routes = contracts.routes()
        cls.spec = json.loads((BASE / "openapi.json").read_text(encoding="utf-8"))

    def operation(self, path, verb="GET"):
        return deepcopy(self.spec["paths"][path][verb.lower()])

    def check(self, path, operation, verb="GET", handlers=None):
        return contracts.parameters(f"{verb} {path}", handlers or self.routes[verb, path], operation)

    def test_real_list_variants(self):
        for path, expected in [
            (PETS, dict(full="PetDto", compact="PetCard", dashboard="DashboardPet", directory="DirectoryPet")),
            (PETS + "/locations", dict(full="LocationDTO", compact="MapPoint", dashboard="DashboardPoint")),
            (GROUPS, dict(full="SearchGroupDto", compact="SearchGroupCard")),
            (GROUP + "/volunteers", dict(full="VolunteerDto", compact="VolunteerCard")),
        ]:
            with self.subTest(path=path):
                self.assertEqual(self.check(path, self.operation(path)), expected)

    def test_wrong_context_or_missing_list_schema(self):
        op = self.operation(PETS)
        context = next(p for p in op["parameters"] if p["name"] == "context")
        context["schema"]["enum"].remove("directory")
        with self.assertRaisesRegex(ValueError, "contextos"):
            self.check(PETS, op)
        op = self.operation(GROUPS)
        op["responses"]["200"]["content"][contracts.JSON]["schema"]["anyOf"].pop()
        with self.assertRaisesRegex(ValueError, "lista por cada vista"):
            self.check(GROUPS, op)

    def test_prefer_is_an_optional_header_for_both_content_types(self):
        op = self.operation(GROUPS, "POST")
        prefer = next(p for p in op["parameters"] if p["name"] == "Prefer")
        for key, value in (("in", "query"), ("required", True)):
            with self.subTest(key=key), self.assertRaisesRegex(ValueError, "Prefer"):
                self.check(GROUPS, {**op, "parameters": [{**prefer, key: value}]}, "POST")
        handlers = list(self.routes["POST", GROUPS])
        args = [a for a in handlers[0].arguments if a[0] != "RequestHeader"]
        handlers[0] = handlers[0]._replace(arguments=args)
        with self.assertRaisesRegex(ValueError, "Prefer"):
            self.check(GROUPS, op, "POST", handlers)

    def test_minimal_responses(self):
        for path, verb, status, header in [
            (GROUPS, "POST", "201", "Location"),
            (GROUP, "PUT", "204", "Preference-Applied"),
            (GROUP + "/close", "POST", "204", "Preference-Applied"),
        ]:
            with self.subTest(path=path):
                op = self.operation(path, verb)
                del op["responses"][status]["headers"][header]
                with self.assertRaisesRegex(ValueError, header):
                    self.check(path, op, verb)
        op = self.operation(GROUP, "PUT")
        op["responses"]["204"]["content"] = op["responses"]["200"]["content"]
        with self.assertRaisesRegex(ValueError, "204"):
            self.check(GROUP, op, "PUT")

    def test_rejoin_pagination_has_no_unconditional_default(self):
        path = GROUP + "/rejoin-requests"
        op = self.operation(path)
        self.check(path, op)
        for p in op["parameters"]:
            if p["name"] in ("page", "size"):
                with self.subTest(name=p["name"]), self.assertRaisesRegex(ValueError, p["name"]):
                    p["schema"]["default"] = 1
                    self.check(path, op)
                del p["schema"]["default"]

    def test_projection_fields_and_types_match_java(self):
        schema = deepcopy(self.spec["components"]["schemas"]["SearchGroupCard"])
        schema["properties"]["membersCount"]["format"] = "int32"
        with self.assertRaisesRegex(ValueError, "membersCount"):
            contracts.check_record("SearchGroupCard", schema)
        schema = deepcopy(self.spec["components"]["schemas"]["DirectoryPet"])
        schema["properties"]["imei"] = {"type": "string"}
        with self.assertRaisesRegex(ValueError, "imei"):
            contracts.check_record("DirectoryPet", schema)

    def test_dashboard_example_cannot_pass_as_another_valid_view(self):
        op = self.operation(PETS)
        examples = op["responses"]["200"]["content"][contracts.JSON]["examples"]
        examples["dashboard"]["value"] = examples["directory"]["value"]
        with self.assertRaisesRegex(ValueError, "dashboard"):
            contracts.examples(self.spec, {("GET", PETS): op}, {("GET", PETS): self.check(PETS, op)})


if __name__ == "__main__":
    unittest.main()
