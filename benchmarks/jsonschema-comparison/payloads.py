"""Tool arguments to probe. The server's binding decides whether each one is valid (the ground truth)."""

ADDRESS = {"street": "1 Main St", "city": "Colombo"}
FIELDS = {"required": "a", "nilable": None, "frozen": "f"}
CIRCLE = {"kind": "circle", "radius": 1.5}
CONSTRAINED = {"code": "abc", "quantity": 5, "tags": ["x"]}

PAYLOADS = {
    "primitives": [
        ("valid", {"i": 1, "f": 1.5, "d": 2.25, "s": "x", "b": True}),
        ("float given integer", {"i": 1, "f": 3, "d": 2, "s": "x", "b": True}),
        ("int given 1.0", {"i": 1.0, "f": 1.5, "d": 2.25, "s": "x", "b": True}),
        ("int given 1.5", {"i": 1.5, "f": 1.5, "d": 2.25, "s": "x", "b": True}),
        ("int given string", {"i": "1", "f": 1.5, "d": 2.25, "s": "x", "b": True}),
        ("boolean given string", {"i": 1, "f": 1.5, "d": 2.25, "s": "x", "b": "true"}),
        ("string given number", {"i": 1, "f": 1.5, "d": 2.25, "s": 5, "b": True}),
        ("missing argument", {"i": 1, "f": 1.5, "d": 2.25, "b": True}),
        ("unknown argument", {"i": 1, "f": 1.5, "d": 2.25, "s": "x", "b": True, "extra": 1}),
        ("null argument", {"i": None, "f": 1.5, "d": 2.25, "s": "x", "b": True}),
    ],
    "intSubtypes": [
        ("valid", {"octet": 255, "small": -128, "port": 65535, "letter": "a"}),
        ("byte 256", {"octet": 256, "small": 0, "port": 0, "letter": "a"}),
        ("byte -1", {"octet": -1, "small": 0, "port": 0, "letter": "a"}),
        ("Signed8 -129", {"octet": 0, "small": -129, "port": 0, "letter": "a"}),
        ("Unsigned16 65536", {"octet": 0, "small": 0, "port": 65536, "letter": "a"}),
        ("Char of two", {"octet": 0, "small": 0, "port": 0, "letter": "ab"}),
        ("Char empty", {"octet": 0, "small": 0, "port": 0, "letter": ""}),
    ],
    "optionality": [
        ("valid", {"query": "q", "limit": 3}),
        ("null query", {"query": None}),
        ("missing nilable query", {}),
        ("missing default", {"query": "q"}),
        ("null default", {"query": "q", "limit": None}),
        ("limit given string", {"query": "q", "limit": "5"}),
    ],
    "arrays": [
        ("valid", {"names": ["a"], "triple": [1, 2, 3], "matrix": [[1], [2, 3]], "blobs": [1, "a", None]}),
        ("fixed array too short", {"names": [], "triple": [1, 2], "matrix": [], "blobs": []}),
        ("fixed array too long", {"names": [], "triple": [1, 2, 3, 4], "matrix": [], "blobs": []}),
        ("wrong member", {"names": [1], "triple": [1, 2, 3], "matrix": [], "blobs": []}),
        ("not nested", {"names": [], "triple": [1, 2, 3], "matrix": [1], "blobs": []}),
    ],
    "tuples": [
        ("valid", {"pair": ["a", 1], "head": [1]}),
        ("rest members", {"pair": ["a", 1], "head": [1, "a", "b"]}),
        ("pair too short", {"pair": ["a"], "head": [1]}),
        ("pair too long", {"pair": ["a", 1, 2], "head": [1]}),
        ("pair swapped", {"pair": [1, "a"], "head": [1]}),
        ("wrong rest member", {"pair": ["a", 1], "head": [1, 2]}),
        ("empty head", {"pair": ["a", 1], "head": []}),
    ],
    "maps": [
        ("valid", {"labels": {"a": "b"}, "extra": {"x": [1]}, "sites": {"hq": ADDRESS}}),
        ("wrong map value", {"labels": {"a": 1}, "extra": {}, "sites": {}}),
        ("record map value missing field", {"labels": {}, "extra": {}, "sites": {"hq": {"street": "s"}}}),
        ("not a map", {"labels": [], "extra": {}, "sites": {}}),
    ],
    "recordFields": [
        ("valid", {"fields": FIELDS}),
        ("every field", {"fields": {**FIELDS, "optional": "o", "nilableOptional": None, "defaulted": 1}}),
        ("missing required nilable", {"fields": {"required": "a", "frozen": "f"}}),
        ("null optional", {"fields": {**FIELDS, "optional": None}}),
        ("missing readonly", {"fields": {"required": "a", "nilable": None}}),
        ("unknown field", {"fields": {**FIELDS, "other": 1}}),
    ],
    "openRecords": [
        ("valid", {"settings": {"mode": "m"}, "bag": {"id": "1"}}),
        ("open record extra field", {"settings": {"mode": "m", "x": [1, {"y": None}]}, "bag": {"id": "1"}}),
        ("rest field string", {"settings": {"mode": "m"}, "bag": {"id": "1", "k": "v"}}),
        ("rest field wrong type", {"settings": {"mode": "m"}, "bag": {"id": "1", "k": 2}}),
    ],
    "literalEnum": [
        ("valid", {"color": "RED"}),
        ("unknown member", {"color": "PURPLE"}),
        ("lowercase member", {"color": "red"}),
    ],
    "literalStrings": [
        ("valid", {"direction": "asc"}),
        ("unknown literal", {"direction": "up"}),
    ],
    "literalSingleton": [
        ("valid", {"version": "v1"}),
        ("wrong singleton", {"version": "v2"}),
    ],
    "literalInts": [
        ("valid", {"level": 2}),
        ("out of set", {"level": 4}),
        ("given 2.0", {"level": 2.0}),
        ("given string", {"level": "2"}),
    ],
    "literalFloats": [
        ("valid", {"ratio": 0.5}),
        ("out of set", {"ratio": 2.5}),
        ("given 1", {"ratio": 1}),
    ],
    "unions": [
        ("circle", {"shape": CIRCLE, "idOrName": 1, "amount": 1}),
        ("square", {"shape": {"kind": "square", "side": 2}, "idOrName": "n", "amount": 1.5}),
        ("mismatched kind", {"shape": {"kind": "circle", "side": 2}, "idOrName": 1, "amount": 1}),
        ("unknown kind", {"shape": {"kind": "triangle", "radius": 1}, "idOrName": 1, "amount": 1}),
        ("union given boolean", {"shape": CIRCLE, "idOrName": True, "amount": 1}),
    ],
    "recursive": [
        ("leaf", {"tree": {"value": 1}}),
        ("nested", {"tree": {"value": 1, "left": {"value": 2, "right": {"value": 3}}, "right": None}}),
        ("bad nested value", {"tree": {"value": 1, "left": {"value": "x"}}}),
        ("unknown nested field", {"tree": {"value": 1, "left": {"value": 2, "colour": "red"}}}),
    ],
    "openData": [
        ("objects", {"payload": {"a": [1, None]}, "anything": {"b": 1}, "bag": {"c": {"d": [1]}}}),
        ("scalars", {"payload": None, "anything": "x", "bag": {}}),
        ("bag not a map", {"payload": 1, "anything": 1, "bag": [1]}),
    ],
    "tables": [
        ("valid", {"rows": [{"id": 1, "label": "a"}, {"id": 2, "label": "b"}]}),
        ("duplicate key", {"rows": [{"id": 1, "label": "a"}, {"id": 1, "label": "b"}]}),
        ("bad row", {"rows": [{"id": "1", "label": "a"}]}),
    ],
    "constraints": [
        ("valid", {"input": CONSTRAINED}),
        ("string too short", {"input": {**CONSTRAINED, "code": "ab"}}),
        ("pattern mismatch", {"input": {**CONSTRAINED, "code": "ABC"}}),
        ("int above maximum", {"input": {**CONSTRAINED, "quantity": 101}}),
        ("array too long", {"input": {**CONSTRAINED, "tags": ["a", "b", "c"]}}),
    ],
    "keywords": [
        ("valid", {"keyword": {"type": "t", "from": 1}}),
        ("escaped key", {"keyword": {"'type": "t", "'from": 1}}),
    ],
    "crossModule": [
        ("valid", {"order": {"customer": {"name": "n", "address": ADDRESS}, "shipTo": ADDRESS}}),
        ("with optional parts", {"order": {"customer": {"name": "n", "address": ADDRESS, "phones": ["1"]},
                                           "shipTo": {**ADDRESS, "country": "US"}, "billTo": ADDRESS}}),
        ("nested missing field", {"order": {"customer": {"name": "n", "address": {"street": "s"}},
                                            "shipTo": ADDRESS}}),
    ],
    "nilableRecord": [
        ("valid", {"address": ADDRESS, "wrapped": {"label": "l"}}),
        ("null record", {"address": None, "wrapped": {"label": "l"}}),
        ("bad readonly record", {"address": None, "wrapped": {"label": 1}}),
    ],
}
