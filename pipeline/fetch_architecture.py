#!/usr/bin/env python3
"""Fetch notable architecture master data from Wikidata and Wikipedia.

Generates static JSON files (`buildings.json` and `manifest.json`) suitable for
offline-first consumption by an Android app via GitHub static hosting.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import time
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

WIKIDATA_SPARQL_URL = "https://query.wikidata.org/sparql"
USER_AGENT = "ArchitectureMapApp/0.1 (https://github.com/local/architecture-map; personal-use)"
SCHEMA_VERSION = 1

WKT_POINT_RE = re.compile(r"Point\(\s*([-+]?\d+(?:\.\d+)?)\s+([-+]?\d+(?:\.\d+)?)\s*\)")
YEAR_RE = re.compile(r"^(-?\d+)-")

JAPAN_PREFECTURES = (
    "北海道", "青森県", "岩手県", "宮城県", "秋田県", "山形県", "福島県",
    "茨城県", "栃木県", "群馬県", "埼玉県", "千葉県", "東京都", "神奈川県",
    "新潟県", "富山県", "石川県", "福井県", "山梨県", "長野県", "岐阜県",
    "静岡県", "愛知県", "三重県", "滋賀県", "京都府", "大阪府", "兵庫県",
    "奈良県", "和歌山県", "鳥取県", "島根県", "岡山県", "広島県", "山口県",
    "徳島県", "香川県", "愛媛県", "高知県", "福岡県", "佐賀県", "長崎県",
    "熊本県", "大分県", "宮崎県", "鹿児島県", "沖縄県",
)
JAPAN_PREFECTURE_SET = set(JAPAN_PREFECTURES)
PREF_PATTERN = "|".join(sorted(JAPAN_PREFECTURES, key=len, reverse=True))
SUMMARY_ADMIN_RE = re.compile(
    rf"({PREF_PATTERN})"
    r"(?:([^\s、。・「」（）]{1,10}?市[^\s、。・「」（）]{1,8}?区"
    r"|[^\s、。・「」（）]{1,10}?[市区町村]))?"
)


def build_sparql_query(preset: str, limit: int) -> str:
    """Build a SPARQL query for the requested preset."""
    limit_clause = f"LIMIT {limit}" if limit > 0 else ""

    if preset == "japan":
        inner_query = f"""
  {{
    SELECT DISTINCT ?item ?coord ?jaWiki ?enWiki WHERE {{
      ?item wdt:P17 wd:Q17 ;
            wdt:P625 ?coord ;
            wdt:P84 ?architect .
      ?jaWiki schema:about ?item ;
              schema:isPartOf <https://ja.wikipedia.org/> .
      OPTIONAL {{
        ?enWiki schema:about ?item ;
                schema:isPartOf <https://en.wikipedia.org/> .
      }}
    }}
    {limit_clause}
  }}
"""
    elif preset == "pritzker":
        inner_query = f"""
  {{
    SELECT DISTINCT ?item ?coord ?jaWiki ?enWiki WHERE {{
      ?architect wdt:P166 wd:Q133160 .
      ?item wdt:P84 ?architect ;
            wdt:P625 ?coord .
      OPTIONAL {{
        ?jaWiki schema:about ?item ;
                schema:isPartOf <https://ja.wikipedia.org/> .
      }}
      OPTIONAL {{
        ?enWiki schema:about ?item ;
                schema:isPartOf <https://en.wikipedia.org/> .
      }}
      FILTER(BOUND(?jaWiki) || BOUND(?enWiki))
    }}
    {limit_clause}
  }}
"""
    else:
        raise ValueError(f"Unsupported preset: {preset}")

    return f"""
SELECT DISTINCT
  ?item ?itemLabel ?itemLabelEn
  ?architectLabel
  ?coord
  ?inception
  ?styleLabel
  ?loc1Label ?loc2Label ?loc3Label ?loc4Label
  ?countryLabel
  ?jaWiki ?enWiki
WHERE {{
{inner_query}
  ?item wdt:P84 ?architect .
  OPTIONAL {{ ?item wdt:P571 ?inception . }}
  OPTIONAL {{ ?item wdt:P149 ?style . }}
  OPTIONAL {{
    ?item wdt:P131 ?loc1 .
    OPTIONAL {{
      ?loc1 wdt:P131 ?loc2 .
      OPTIONAL {{
        ?loc2 wdt:P131 ?loc3 .
        OPTIONAL {{ ?loc3 wdt:P131 ?loc4 . }}
      }}
    }}
  }}
  OPTIONAL {{ ?item wdt:P17 ?country . }}
  OPTIONAL {{
    ?item rdfs:label ?itemLabelEn .
    FILTER(LANG(?itemLabelEn) = "en")
  }}
  SERVICE wikibase:label {{
    bd:serviceParam wikibase:language "ja,en" .
  }}
}}
""".strip()


def http_get_json(url: str, params: dict[str, str] | None = None, headers: dict[str, str] | None = None, timeout: int = 60, retries: int = 3) -> Any:
    """Perform an HTTP GET request with retry/backoff and return parsed JSON."""
    full_url = url
    if params:
        full_url = f"{url}?{urllib.parse.urlencode(params)}"

    req_headers = {"User-Agent": USER_AGENT}
    if headers:
        req_headers.update(headers)

    last_error: Exception | None = None
    for attempt in range(1, retries + 1):
        req = urllib.request.Request(full_url, headers=req_headers, method="GET")
        try:
            with urllib.request.urlopen(req, timeout=timeout) as resp:
                raw = resp.read().decode("utf-8")
                return json.loads(raw)
        except urllib.error.HTTPError as exc:
            last_error = exc
            body = exc.read().decode("utf-8", errors="replace")[:500]
            if exc.code == 429:
                retry_after = exc.headers.get("Retry-After")
                wait_sec = int(retry_after) if retry_after and retry_after.isdigit() else 62
                if attempt < retries and wait_sec <= 70:
                    print(f"      Rate limited (429). Waiting {wait_sec}s before retry...")
                    time.sleep(wait_sec)
                    continue
                raise RuntimeError(f"Rate limited (HTTP 429) from {url} (Retry-After={retry_after}): {body}") from exc
            if exc.code in (400, 403, 404):
                raise RuntimeError(f"HTTP {exc.code} from {url}: {body}") from exc
            if attempt < retries:
                time.sleep(2.0 * attempt)
        except (urllib.error.URLError, TimeoutError, json.JSONDecodeError) as exc:
            last_error = exc
            if attempt < retries:
                time.sleep(2.0 * attempt)
    raise RuntimeError(f"Failed request to {url} after {retries} attempts: {last_error}")


def parse_qid(uri: str) -> str:
    """Extract Wikidata QID from entity URI."""
    return uri.rsplit("/", 1)[-1]


def parse_coord(wkt: str) -> tuple[float, float] | None:
    """Parse WKT Point(lon lat) into (latitude, longitude)."""
    match = WKT_POINT_RE.search(wkt)
    if not match:
        return None
    lon = float(match.group(1))
    lat = float(match.group(2))
    return round(lat, 6), round(lon, 6)


def parse_year(value: str | None) -> int | None:
    """Extract integer year from a Wikidata date literal."""
    if not value:
        return None
    match = YEAR_RE.match(value)
    if not match:
        return None
    return int(match.group(1))


def normalize_image_url(url: str | None, width: int = 800) -> str | None:
    """Convert Wikimedia Commons FilePath URL to HTTPS with mobile-friendly width."""
    if not url:
        return None
    if url.startswith("http://"):
        url = "https://" + url[len("http://"):]
    if "Special:FilePath/" in url and "width=" not in url:
        sep = "&" if "?" in url else "?"
        url = f"{url}{sep}width={width}"
    return url


def extract_wiki_title(wiki_url: str | None) -> str | None:
    """Extract decoded Wikipedia page title from a Wikipedia URL."""
    if not wiki_url:
        return None
    parsed = urllib.parse.urlparse(wiki_url)
    prefix = "/wiki/"
    if not parsed.path.startswith(prefix):
        return None
    return urllib.parse.unquote(parsed.path[len(prefix):])


def clean_label(value: str | None, fallback_qid: str | None = None) -> str | None:
    """Return None when Wikidata falls back to a raw QID instead of a human label."""
    if not value:
        return None
    if fallback_qid and value == fallback_qid:
        return None
    if re.fullmatch(r"Q\d+", value):
        return None
    return value.strip()


def extract_admin_from_chain(chain: list[str | None]) -> tuple[str | None, str | None, str | None]:
    """Extract (prefecture, municipality, fallback_location) from P131 label chain."""
    labels = [lbl for lbl in chain if lbl]
    if not labels:
        return None, None, None

    prefecture: str | None = None
    city: str | None = None
    ward: str | None = None
    town_village: str | None = None

    for lbl in labels:
        if prefecture is None and lbl in JAPAN_PREFECTURE_SET:
            prefecture = lbl
        elif city is None and lbl.endswith("市"):
            city = lbl
        elif ward is None and lbl.endswith("区") and lbl != "特別区":
            ward = lbl
        elif lbl.endswith(("町", "村")):
            # Prefer higher-level town/village over sub-neighborhoods when walking up P131
            town_village = lbl

    municipality: str | None = None
    if city and ward:
        municipality = f"{city}{ward}"
    elif city:
        municipality = city
    elif ward:
        municipality = ward
    elif town_village and prefecture:
        municipality = town_village

    return prefecture, municipality, labels[0]


def aggregate_sparql_rows(bindings: list[dict[str, Any]]) -> list[dict[str, Any]]:
    """Group SPARQL rows by Wikidata QID into clean building records."""
    records: dict[str, dict[str, Any]] = {}

    for row in bindings:
        item_uri = row.get("item", {}).get("value")
        if not item_uri:
            continue
        qid = parse_qid(item_uri)

        coord_str = row.get("coord", {}).get("value")
        coords = parse_coord(coord_str) if coord_str else None
        if coords is None:
            continue

        chain = [
            clean_label(row.get(f"loc{i}Label", {}).get("value"))
            for i in range(1, 5)
        ]
        prefecture, municipality, fallback_loc = extract_admin_from_chain(chain)

        entry = records.get(qid)
        if entry is None:
            name = clean_label(row.get("itemLabel", {}).get("value"), qid) or qid
            name_en = clean_label(row.get("itemLabelEn", {}).get("value"), qid)
            ja_wiki = row.get("jaWiki", {}).get("value")
            en_wiki = row.get("enWiki", {}).get("value")

            entry = {
                "id": qid,
                "name": name,
                "name_en": name_en,
                "architects": [],
                "inception_year": parse_year(row.get("inception", {}).get("value")),
                "latitude": coords[0],
                "longitude": coords[1],
                "country": clean_label(row.get("countryLabel", {}).get("value")),
                "prefecture": prefecture,
                "municipality": municipality,
                "location": fallback_loc,
                "styles": [],
                "summary": None,
                "wikipedia_url": ja_wiki or en_wiki,
                "wikidata_url": f"https://www.wikidata.org/wiki/{qid}",
                "_ja_title": extract_wiki_title(ja_wiki),
                "_en_title": extract_wiki_title(en_wiki),
            }
            records[qid] = entry

        architect = clean_label(row.get("architectLabel", {}).get("value"))
        if architect and architect not in entry["architects"]:
            entry["architects"].append(architect)

        style = clean_label(row.get("styleLabel", {}).get("value"))
        if style and style not in entry["styles"]:
            entry["styles"].append(style)

        if entry["inception_year"] is None:
            entry["inception_year"] = parse_year(row.get("inception", {}).get("value"))
        if entry["prefecture"] is None and prefecture is not None:
            entry["prefecture"] = prefecture
        if entry["municipality"] is None and municipality is not None:
            entry["municipality"] = municipality
        if entry["location"] is None and fallback_loc is not None:
            entry["location"] = fallback_loc
        if entry["country"] is None:
            entry["country"] = clean_label(row.get("countryLabel", {}).get("value"))

    result = list(records.values())
    result.sort(key=lambda b: (b["name"], b["id"]))
    return result


def fetch_wikipedia_summaries(titles: list[str], lang: str = "ja", max_chars: int = 400) -> dict[str, str]:
    """Batch-fetch plain-text intro summaries from Wikipedia Action API."""
    summaries: dict[str, str] = {}
    unique_titles = list(dict.fromkeys(t for t in titles if t))
    if not unique_titles:
        return summaries

    endpoint = f"https://{lang}.wikipedia.org/w/api.php"
    batch_size = 20  # MediaWiki exlimit max is 20 for extracts

    for i in range(0, len(unique_titles), batch_size):
        batch = unique_titles[i : i + batch_size]
        params = {
            "action": "query",
            "prop": "extracts",
            "exintro": "1",
            "explaintext": "1",
            "exlimit": "max",
            "redirects": "1",
            "format": "json",
            "formatversion": "2",
            "titles": "|".join(batch),
        }
        data = http_get_json(endpoint, params=params, timeout=30)
        query = data.get("query", {})

        # Map normalized/redirected titles back to original requested titles
        norm_map: dict[str, str] = {}
        for item in query.get("normalized", []):
            norm_map[item["to"]] = item["from"]
        redir_map: dict[str, str] = {}
        for item in query.get("redirects", []):
            redir_map[item["to"]] = item["from"]

        for page in query.get("pages", []):
            extract = (page.get("extract") or "").strip()
            if not extract:
                continue
            extract = re.sub(r"\s+", " ", extract)
            if max_chars > 0 and len(extract) > max_chars:
                extract = extract[: max_chars - 1].rstrip() + "…"

            title = page.get("title", "")
            # Store under canonical title and any mapped original title
            candidates = {title, title.replace(" ", "_")}
            step1 = redir_map.get(title)
            if step1:
                candidates.add(step1)
                candidates.add(step1.replace(" ", "_"))
                step0 = norm_map.get(step1)
                if step0:
                    candidates.add(step0)
                    candidates.add(step0.replace(" ", "_"))
            step_norm = norm_map.get(title)
            if step_norm:
                candidates.add(step_norm)
                candidates.add(step_norm.replace(" ", "_"))

            for key in candidates:
                summaries[key] = extract

        if i + batch_size < len(unique_titles):
            time.sleep(0.2)

    return summaries


def enrich_with_summaries(buildings: list[dict[str, Any]], max_chars: int = 400) -> None:
    """Attach Japanese (or fallback English) Wikipedia summaries in-place."""
    ja_titles = [b["_ja_title"] for b in buildings if b.get("_ja_title")]
    ja_summaries = fetch_wikipedia_summaries(ja_titles, lang="ja", max_chars=max_chars)

    en_titles = [
        b["_en_title"]
        for b in buildings
        if not b.get("_ja_title") and b.get("_en_title")
    ]
    en_summaries = fetch_wikipedia_summaries(en_titles, lang="en", max_chars=max_chars)

    for b in buildings:
        ja_title = b.pop("_ja_title", None)
        en_title = b.pop("_en_title", None)
        summary = None
        if ja_title:
            summary = ja_summaries.get(ja_title) or ja_summaries.get(ja_title.replace("_", " "))
        if not summary and en_title:
            summary = en_summaries.get(en_title) or en_summaries.get(en_title.replace("_", " "))
        b["summary"] = summary

        # Fallback: extract Japanese prefecture/municipality from Wikipedia intro
        if summary and (not b.get("prefecture") or not b.get("municipality")):
            match = SUMMARY_ADMIN_RE.search(summary)
            if match:
                if not b.get("prefecture"):
                    b["prefecture"] = match.group(1)
                if not b.get("municipality") and match.group(2):
                    b["municipality"] = match.group(2)

        # Normalize location display string
        pref = b.get("prefecture")
        muni = b.get("municipality")
        if pref or muni:
            b["location"] = f"{pref or ''}{muni or ''}"


def write_outputs(buildings: list[dict[str, Any]], out_dir: Path, preset: str) -> tuple[Path, Path]:
    """Write buildings.json and manifest.json and return their paths."""
    out_dir.mkdir(parents=True, exist_ok=True)
    generated_at = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    data_version = datetime.now(timezone.utc).strftime("%Y%m%d-%H%M%S")

    buildings_payload = {
        "schema_version": SCHEMA_VERSION,
        "generated_at": generated_at,
        "preset": preset,
        "count": len(buildings),
        "buildings": buildings,
    }
    buildings_json = json.dumps(buildings_payload, ensure_ascii=False, indent=2) + "\n"
    buildings_path = out_dir / "buildings.json"
    buildings_path.write_text(buildings_json, encoding="utf-8")

    sha256 = hashlib.sha256(buildings_json.encode("utf-8")).hexdigest()
    manifest_payload = {
        "schema_version": SCHEMA_VERSION,
        "data_version": data_version,
        "generated_at": generated_at,
        "preset": preset,
        "count": len(buildings),
        "data_file": "buildings.json",
        "sha256": sha256,
    }
    manifest_path = out_dir / "manifest.json"
    manifest_path.write_text(json.dumps(manifest_payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    return buildings_path, manifest_path


def main() -> int:
    parser = argparse.ArgumentParser(description="Fetch architecture master data from Wikidata & Wikipedia.")
    parser.add_argument(
        "--preset",
        choices=["japan", "pritzker"],
        default="japan",
        help="Target dataset preset (default: japan)",
    )
    parser.add_argument(
        "--limit",
        type=int,
        default=100,
        help="Max SPARQL rows to fetch (0 for no limit; default: 100)",
    )
    parser.add_argument(
        "--out-dir",
        type=Path,
        default=Path(__file__).resolve().parent.parent / "data",
        help="Output directory for buildings.json and manifest.json",
    )
    parser.add_argument(
        "--skip-wikipedia",
        action="store_true",
        help="Skip fetching Wikipedia intro summaries",
    )
    parser.add_argument(
        "--max-summary-chars",
        type=int,
        default=400,
        help="Maximum character length for Wikipedia summaries (default: 400)",
    )
    args = parser.parse_args()

    print(f"[1/3] Querying Wikidata SPARQL (preset={args.preset}, limit={args.limit})...")
    sparql = build_sparql_query(args.preset, args.limit)
    sparql_result = http_get_json(
        WIKIDATA_SPARQL_URL,
        params={"query": sparql, "format": "json"},
        headers={"Accept": "application/sparql-results+json"},
        timeout=60,
    )
    bindings = sparql_result.get("results", {}).get("bindings", [])
    print(f"      Retrieved {len(bindings)} raw SPARQL rows.")

    buildings = aggregate_sparql_rows(bindings)
    print(f"      Aggregated into {len(buildings)} unique buildings.")

    if not args.skip_wikipedia and buildings:
        print("[2/3] Fetching Wikipedia summaries...")
        enrich_with_summaries(buildings, max_chars=args.max_summary_chars)
        with_summary = sum(1 for b in buildings if b.get("summary"))
        print(f"      Attached summaries to {with_summary}/{len(buildings)} buildings.")
    else:
        for b in buildings:
            b.pop("_ja_title", None)
            b.pop("_en_title", None)

    print(f"[3/3] Writing output files to {args.out_dir}...")
    buildings_path, manifest_path = write_outputs(buildings, args.out_dir, args.preset)
    print(f"      Done: {buildings_path} ({len(buildings)} buildings), {manifest_path}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
