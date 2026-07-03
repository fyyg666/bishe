#!/usr/bin/env python3
"""
Recursive Maven dependency resolver.
Parses POMs recursively, resolves versions via properties + BOM,
downloads all POMs and JARs via curl in parallel.
This avoids the slow Maven-per-URL-timeout loop.
"""
import re, os, sys, subprocess
import xml.etree.ElementTree as ET
from concurrent.futures import ThreadPoolExecutor, as_completed
from urllib.parse import quote

MIRROR = "https://maven.aliyun.com/repository/central"
LOCAL = "/root/.m2/repository"
NS = '{http://maven.apache.org/POM/4.0.0}'

# State
bom_versions = {}      # (gid, aid) -> version, from spring-boot-dependencies
processed = set()      # (gid, aid, ver) already parsed
to_process = []        # queue of (gid, aid, ver) to parse
all_artifacts = set()  # (gid, aid, ver) needing JAR download
pom_cache = {}         # (gid, aid, ver) -> parsed root element or None

def path_for(gid, aid, ver):
    return f"{LOCAL}/{gid.replace('.', '/')}/{aid}/{ver}"

def download_pom(gid, aid, ver):
    """Download a POM if not present. Return parsed root or None."""
    key = (gid, aid, ver)
    if key in pom_cache:
        return pom_cache[key]
    dest_dir = path_for(gid, aid, ver)
    dest = f"{dest_dir}/{aid}-{ver}.pom"
    if not (os.path.exists(dest) and os.path.getsize(dest) > 0):
        os.makedirs(dest_dir, exist_ok=True)
        url = f"{MIRROR}/{gid.replace('.', '/')}/{aid}/{ver}/{aid}-{ver}.pom"
        r = subprocess.run(['curl', '-sSf', '--connect-timeout', '10', '--max-time', '60', '-o', dest, url],
                         capture_output=True, timeout=70)
        if r.returncode != 0:
            if os.path.exists(dest): os.remove(dest)
            pom_cache[key] = None
            return None
    try:
        # Strip XML namespaces for easier parsing
        with open(dest) as f:
            content = f.read()
        content_ns = re.sub(r'xmlns="[^"]+"', '', content, count=1)
        root = ET.fromstring(content_ns)
        pom_cache[key] = root
        return root
    except Exception as e:
        print(f"  [POM parse fail] {gid}:{aid}:{ver}: {e}", file=sys.stderr)
        pom_cache[key] = None
        return None

def download_jar(gid, aid, ver):
    """Download a JAR if not present."""
    dest_dir = path_for(gid, aid, ver)
    dest = f"{dest_dir}/{aid}-{ver}.jar"
    if os.path.exists(dest) and os.path.getsize(dest) > 0:
        return True
    os.makedirs(dest_dir, exist_ok=True)
    url = f"{MIRROR}/{gid.replace('.', '/')}/{aid}/{ver}/{aid}-{ver}.jar"
    r = subprocess.run(['curl', '-sSf', '--connect-timeout', '10', '--max-time', '120', '-o', dest, url],
                     capture_output=True, timeout=130)
    if r.returncode != 0:
        if os.path.exists(dest): os.remove(dest)
        return False
    return True

def extract_props(root):
    """Extract <properties> from a POM root."""
    props = {}
    pe = root.find('properties')
    if pe is not None:
        for child in pe:
            tag = child.tag.replace(NS, '')
            props[tag] = (child.text or '').strip()
    return props

def resolve_ver(ver, props):
    """Resolve ${...} placeholders in a version string using props."""
    if ver is None:
        return None
    for _ in range(5):
        m = re.findall(r'\$\{([^}]+)\}', ver)
        if not m:
            return ver
        changed = False
        for var in m:
            if var in props:
                ver = ver.replace('${' + var + '}', props[var])
                changed = True
        if not changed:
            return None
    return ver if '${' not in ver else None

def get_parent_and_props(gid, aid, ver, root, depth=0):
    """Get merged properties from this POM and its parent chain."""
    if root is None or depth > 8:
        return {}
    props = extract_props(root)
    parent = root.find('parent')
    if parent is not None:
        pgid = (parent.findtext('groupId') or '').strip()
        paid = (parent.findtext('artifactId') or '').strip()
        pver = (parent.findtext('version') or '').strip()
        if pgid and paid and pver:
            pver_resolved = resolve_ver(pver, props) or pver
            proot = download_pom(pgid, paid, pver_resolved)
            parent_props = get_parent_and_props(pgid, paid, pver_resolved, proot, depth + 1)
            # Parent properties first, then this POM's (child overrides)
            merged = dict(parent_props)
            merged.update(props)
            return merged
    return props

def parse_deps(root):
    """Extract dependencies from a POM (both under <dependencies> and <dependencyManagement>)."""
    deps = []
    # Direct dependencies
    deps_el = root.find('dependencies')
    if deps_el is not None:
        for dep in deps_el.findall('dependency'):
            deps.append(parse_dep(dep))
    return deps

def parse_dep(dep):
    gid = (dep.findtext('groupId') or '').strip()
    aid = (dep.findtext('artifactId') or '').strip()
    ver = (dep.findtext('version') or '').strip()
    scope = (dep.findtext('scope') or 'compile').strip()
    optional = (dep.findtext('optional') or 'false').strip()
    return (gid, aid, ver, scope, optional)

def load_bom():
    """Load spring-boot-dependencies BOM for version management."""
    bom_path = f"{LOCAL}/org/springframework/boot/spring-boot-dependencies/3.2.5/spring-boot-dependencies-3.2.5.pom"
    if not os.path.exists(bom_path):
        print("BOM not found!", file=sys.stderr)
        return
    with open(bom_path) as f:
        content = f.read()
    content_ns = re.sub(r'xmlns="[^"]+"', '', content, count=1)
    root = ET.fromstring(content_ns)
    # BOM properties
    bom_props = extract_props(root)
    # BOM dependency management
    dm = root.find('dependencyManagement/dependencies')
    if dm is not None:
        for dep in dm.findall('dependency'):
            gid = (dep.findtext('groupId') or '').strip()
            aid = (dep.findtext('artifactId') or '').strip()
            ver = (dep.findtext('version') or '').strip()
            ver = resolve_ver(ver, bom_props)
            if ver and gid and aid:
                bom_versions[(gid, aid)] = ver
    print(f"BOM loaded: {len(bom_versions)} managed versions, {len(bom_props)} properties", file=sys.stderr)
    return bom_props

def process_artifact(gid, aid, ver, bom_props):
    """Process one artifact: download POM, parse deps, queue transitive deps."""
    key = (gid, aid, ver)
    if key in processed:
        return
    processed.add(key)
    all_artifacts.add(key)

    root = download_pom(gid, aid, ver)
    if root is None:
        return

    # Get merged properties (this POM + parent chain)
    merged_props = get_parent_and_props(gid, aid, ver, root)
    # Also include BOM properties
    merged_props_full = dict(bom_props)
    merged_props_full.update(merged_props)

    # Parse dependencies
    deps = parse_deps(root)
    for dgid, daid, dver, dscope, doptional in deps:
        if not dgid or not daid:
            continue
        # Resolve version: try POM version, then BOM
        resolved_ver = None
        if dver:
            resolved_ver = resolve_ver(dver, merged_props_full)
        if not resolved_ver:
            resolved_ver = bom_versions.get((dgid, daid))
        if not resolved_ver:
            continue  # can't resolve version, skip
        # Queue for processing (all scopes, including optional, to be safe)
        if (dgid, daid, resolved_ver) not in processed:
            to_process.append((dgid, daid, resolved_ver))

def main():
    print("=== Loading BOM ===", file=sys.stderr)
    bom_props = load_bom()

    print("=== Reading project pom.xml ===", file=sys.stderr)
    with open('pom.xml') as f:
        proj_content = f.read()
    proj_content_ns = re.sub(r'xmlns="[^"]+"', '', proj_content, count=1)
    proj_root = ET.fromstring(proj_content_ns)

    # Project properties (for resolving ${...} in project deps)
    proj_props = extract_props(proj_root)
    proj_props_full = dict(bom_props)
    proj_props_full.update(proj_props)

    # Project direct dependencies
    proj_deps = parse_deps(proj_root)
    print(f"Project has {len(proj_deps)} direct dependencies", file=sys.stderr)
    for dgid, daid, dver, dscope, dopt in proj_deps:
        if not dgid or not daid:
            continue
        resolved_ver = None
        if dver:
            resolved_ver = resolve_ver(dver, proj_props_full)
        if not resolved_ver:
            resolved_ver = bom_versions.get((dgid, daid))
        if resolved_ver:
            to_process.append((dgid, daid, resolved_ver))
        else:
            print(f"  [unresolved] {dgid}:{daid}:{dver}", file=sys.stderr)

    print(f"\n=== Resolving transitive deps (starting with {len(to_process)}) ===", file=sys.stderr)
    # Process the queue (BFS)
    iteration = 0
    while to_process:
        iteration += 1
        batch = to_process[:]
        to_process.clear()
        for coord in batch:
            process_artifact(*coord, bom_props)
        if iteration % 20 == 0:
            print(f"  Iteration {iteration}: processed={len(processed)}, queued={len(to_process)}, artifacts={len(all_artifacts)}", file=sys.stderr)

    print(f"\n=== Resolution complete: {len(processed)} POMs processed, {len(all_artifacts)} artifacts total ===", file=sys.stderr)

    # Download all JARs in parallel (POMs already downloaded during processing)
    print(f"=== Downloading JARs (parallel x16) ===", file=sys.stderr)
    ok = 0
    fail = 0
    pom_only = 0
    with ThreadPoolExecutor(max_workers=16) as ex:
        futures = {ex.submit(download_jar, g, a, v): (g, a, v) for g, a, v in all_artifacts}
        for i, fut in enumerate(as_completed(futures), 1):
            coord = futures[fut]
            try:
                if fut.result():
                    ok += 1
                else:
                    # Check if it's a POM-only artifact (BOM, parent POM)
                    aid = coord[1]
                    if 'bom' in aid or 'parent' in aid or 'dependencies' in aid or 'build-configuration' in aid:
                        pom_only += 1
                    else:
                        fail += 1
                        if fail <= 20:
                            print(f"  [JAR fail] {coord[0]}:{coord[1]}:{coord[2]}", file=sys.stderr)
            except Exception as e:
                fail += 1
            if i % 100 == 0:
                print(f"  Progress: {i}/{len(all_artifacts)}", file=sys.stderr)

    print(f"\nJAR download: {ok} OK, {pom_only} pom-only, {fail} failed", file=sys.stderr)
    # Clean lastUpdated markers
    subprocess.run(['find', LOCAL, '-name', '*.lastUpdated', '-delete'], capture_output=True)
    print("Done.", file=sys.stderr)

if __name__ == '__main__':
    main()
