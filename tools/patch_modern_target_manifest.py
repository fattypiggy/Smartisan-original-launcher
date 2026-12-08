"""Raise the preserved binary manifest to the modern target SDK.

The launcher is injected with launcher/original/AndroidManifest.xml, so the target SDK and the
permissions that targetSdk 30+ requires must be written there, not only in the text manifest.
The script is idempotent: it updates targetSdkVersion in place and appends only the
uses-permission entries that are still missing.
"""

from pathlib import Path
import struct
import sys

from patch_badge_service_manifest import (
    ANDROID_NS,
    attribute,
    build_pool,
    end_element,
    read_pool,
    start_element,
    u16,
    u32,
)

ROOT = Path(__file__).resolve().parents[1]
MANIFEST = ROOT / "launcher" / "original" / "AndroidManifest.xml"
TARGET_SDK = 37
PERMISSIONS = (
    # targetSdk 30+: package visibility. A Home app has to see every launchable package.
    "android.permission.QUERY_ALL_PACKAGES",
    # targetSdk 33+: update download progress notification needs a runtime grant.
    "android.permission.POST_NOTIFICATIONS",
    # targetSdk 31+: exact restart alarm. USE_EXACT_ALARM is granted at install on API 33+.
    "android.permission.USE_EXACT_ALARM",
    "android.permission.SCHEDULE_EXACT_ALARM",
    # targetSdk 33+: READ_EXTERNAL_STORAGE no longer unlocks WallpaperManager.getDrawable() for
    # the transparent theme's system wallpaper; "All files access" is the remaining user grant.
    "android.permission.MANAGE_EXTERNAL_STORAGE",
)
START_ELEMENT = 0x0102
TYPE_INT_DEC = 0x10


def element_name(data, pos):
    return u32(data, pos + 20)


def iter_chunks(data, start):
    pos = start
    while pos < len(data):
        chunk_type = u16(data, pos)
        chunk_size = u32(data, pos + 4)
        if chunk_size < 8:
            raise ValueError("invalid AXML chunk")
        yield pos, chunk_type, chunk_size
        pos += chunk_size


def main():
    data = bytearray(MANIFEST.read_bytes())
    pool_start, pool_size, strings, flags = read_pool(data)

    def index(value):
        try:
            return strings.index(value)
        except ValueError:
            strings.append(value)
            return len(strings) - 1

    android_ns = index(ANDROID_NS)
    uses_sdk_tag = index("uses-sdk")
    uses_permission_tag = index("uses-permission")
    application_tag = index("application")
    name_attr = index("name")
    target_attr = strings.index("targetSdkVersion")

    # Existing uses-permission names, read before any string is appended.
    existing = set()
    for pos, chunk_type, _ in iter_chunks(data, pool_start + pool_size):
        if chunk_type == START_ELEMENT and element_name(data, pos) == uses_permission_tag:
            attrs = pos + 16 + u16(data, pos + 24)
            for offset in range(u16(data, pos + 28)):
                current = attrs + offset * u16(data, pos + 26)
                if u32(data, current) == android_ns and u32(data, current + 4) == name_attr:
                    existing.add(strings[u32(data, current + 8)])
    missing = [value for value in PERMISSIONS if value not in existing]
    permission_values = [index(value) for value in missing]

    new_pool = build_pool(strings, flags)
    rebuilt = bytearray(data[:pool_start] + new_pool + data[pool_start + pool_size:])
    body = pool_start + len(new_pool)

    target_offset = None
    insert_at = None
    for pos, chunk_type, _ in iter_chunks(rebuilt, body):
        if chunk_type != START_ELEMENT:
            continue
        name = element_name(rebuilt, pos)
        if name == uses_sdk_tag:
            attrs = pos + 16 + u16(rebuilt, pos + 24)
            for offset in range(u16(rebuilt, pos + 28)):
                current = attrs + offset * u16(rebuilt, pos + 26)
                if u32(rebuilt, current) == android_ns and u32(rebuilt, current + 4) == target_attr:
                    target_offset = current
        elif name == application_tag:
            insert_at = pos
            break
    if target_offset is None:
        raise ValueError("uses-sdk targetSdkVersion attribute not found")
    if insert_at is None:
        raise ValueError("application start element not found")
    if rebuilt[target_offset + 15] != TYPE_INT_DEC:
        raise ValueError("targetSdkVersion is not a decimal integer attribute")
    struct.pack_into("<I", rebuilt, target_offset + 16, TARGET_SDK)

    payload = b"".join(
        start_element(uses_permission_tag, [attribute(android_ns, name_attr, value)])
        + end_element(uses_permission_tag)
        for value in permission_values
    )
    rebuilt[insert_at:insert_at] = payload
    reordered = sort_attributes(rebuilt, body)
    struct.pack_into("<I", rebuilt, 4, len(rebuilt))
    MANIFEST.write_bytes(rebuilt)
    print("targetSdkVersion=%d, added permissions: %s, reordered elements: %d"
          % (TARGET_SDK, ", ".join(missing) or "none", reordered))


def sort_attributes(data, body):
    """Order every element's attributes by framework resource id.

    The framework resolves manifest attributes with a single forward merge over the XML
    attributes, so an attribute appended after a higher id is never seen. Earlier patch tools
    appended android:exported at the end of the Launcher activity; targetSdk 31+ rejects the
    package because that exported value is invisible to the parser.
    """
    resource_map = body
    if u16(data, resource_map) != 0x0180:
        raise ValueError("binary manifest has no resource map")
    map_size = u32(data, resource_map + 4)
    ids = struct.unpack_from("<%dI" % ((map_size - 8) // 4), data, resource_map + 8)

    def resource_id(name_index):
        return ids[name_index] if name_index < len(ids) else 0

    changed = 0
    for pos, chunk_type, _ in iter_chunks(data, resource_map):
        if chunk_type != START_ELEMENT:
            continue
        attr_start = u16(data, pos + 24)
        attr_size = u16(data, pos + 26)
        count = u16(data, pos + 28)
        if any(u16(data, pos + offset) for offset in (30, 32, 34)):
            raise ValueError("id/class/style attribute indexes are not supported")
        attrs = pos + 16 + attr_start
        entries = [bytes(data[attrs + i * attr_size:attrs + (i + 1) * attr_size])
                   for i in range(count)]
        ordered = sorted(entries, key=lambda raw: resource_id(struct.unpack_from("<I", raw, 4)[0]))
        if ordered != entries:
            data[attrs:attrs + count * attr_size] = b"".join(ordered)
            changed += 1
    return changed


if __name__ == "__main__":
    sys.exit(main())
