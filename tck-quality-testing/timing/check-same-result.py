#!/usr/bin/env python3
"""Checks that two adapters produced the same ASG tree for one document, so that
the timing compares the same work. An empty `blocks` array counts as no array,
as in the comparison of the official harness. Locations are left out of the
comparison (both adapters write them): acdc ends the location of a block
attribute line one column later than this project does.

Usage: check-same-result.py <first.json> <second.json>
"""
import json
import sys


def normal(node):
    if isinstance(node, dict):
        return {
            key: normal(value)
            for key, value in node.items()
            if key != "location" and not (key == "blocks" and value == [])
        }
    if isinstance(node, list):
        return [normal(item) for item in node]
    return node


first, second = (normal(json.load(open(path))) for path in sys.argv[1:3])
sys.exit(0 if first == second else 1)
