#!/usr/bin/env node
/**
 * 부경대 "교내 식당 주간식단표" 게시판(https://www.pknu.ac.kr/main/399)에서
 * 최신 게시물을 찾아 라일락의 요일별 메뉴를 긁어서 menu/menu.json 을 갱신한다.
 *
 * GitHub Actions에서 매주 실행된다 (이 작업 환경 자체는 외부 사이트 접속이
 * 막혀 있어서 여기서는 테스트 실행이 안 되고, CI에서만 실제로 동작함).
 *
 * 설계 방침:
 * - CSS 클래스/구조가 아니라 "가게 이름" 같은 텍스트를 기준으로 섹션을 찾는다.
 *   학교 사이트가 템플릿을 바꿔도 덜 깨지게 하기 위함.
 * - 파싱에 실패하면 기존 menu.json을 그대로 두고 비정상 종료한다.
 *   (실패했다고 메뉴를 빈 값으로 덮어쓰면 더 나쁨)
 * - 다래락/타보로는 요일 구분 없는 고정 가격표라, 큰 변화가 없는 한 매번
 *   다시 긁을 필요는 적지만, 바뀔 수도 있으니 같이 갱신한다.
 */

const fs = require("fs");
const path = require("path");

const BOARD_URL = "https://www.pknu.ac.kr/main/399";
const OUT_PATH = path.join(__dirname, "..", "menu", "menu.json");

async function fetchText(url) {
  const res = await fetch(url, {
    headers: { "User-Agent": "Mozilla/5.0 (compatible; CafeCounterMenuBot/1.0)" }
  });
  if (!res.ok) throw new Error(`요청 실패 (${res.status}): ${url}`);
  return await res.text();
}

/** 게시물 상세 링크(action=view&no=숫자) 중 "식단표"라는 제목이 걸린 가장 최근 것을 찾는다. */
function findLatestPostUrl(listHtml) {
  // 목록 테이블의 각 행에서 "no=숫자"와 그 근처의 제목 텍스트를 함께 본다.
  const rowRegex = /action=view&(?:amp;)?no=(\d+)[^]*?(?=action=view&(?:amp;)?no=\d+|$)/g;
  let match;
  let best = null;

  while ((match = rowRegex.exec(listHtml)) !== null) {
    const no = Number(match[1]);
    const chunk = match[0];
    if (!/식단표/.test(chunk)) continue;
    if (!best || no > best.no) best = { no, chunk };
  }

  if (!best) {
    throw new Error("목록에서 '식단표' 게시물을 찾지 못했습니다. 게시판 구조가 바뀌었을 수 있습니다.");
  }

  return { no: best.no, url: `${BOARD_URL}?action=view&no=${best.no}` };
}

/** HTML에서 태그를 제거하고 공백을 정리한 순수 텍스트로 만든다. */
function stripTags(html) {
  return html
    .replace(/<br\s*\/?>/gi, "\n")
    .replace(/<[^>]+>/g, " ")
    .replace(/&nbsp;/g, " ")
    .replace(/&amp;/g, "&")
    .replace(/&lt;/g, "<")
    .replace(/&gt;/g, ">")
    .replace(/[ \t]+/g, " ")
    .replace(/\n\s+/g, "\n")
    .trim();
}

/** <table> 하나를 2차원 텍스트 배열로 바꾼다. */
function parseTable(tableHtml) {
  const rows = [];
  const rowRegex = /<tr[^>]*>([\s\S]*?)<\/tr>/gi;
  let rowMatch;
  while ((rowMatch = rowRegex.exec(tableHtml)) !== null) {
    const cellRegex = /<t[dh][^>]*>([\s\S]*?)<\/t[dh]>/gi;
    const cells = [];
    let cellMatch;
    while ((cellMatch = cellRegex.exec(rowMatch[1])) !== null) {
      cells.push(stripTags(cellMatch[1]).replace(/\s+/g, " ").trim());
    }
    if (cells.length) rows.push(cells);
  }
  return rows;
}

/** 본문 HTML에서 특정 가게 이름이 나온 지점부터 다음 가게 이름(또는 끝)까지를 잘라낸다. */
function sliceSection(html, startNeedle, stopNeedles) {
  const startIdx = html.indexOf(startNeedle);
  if (startIdx === -1) return null;

  let endIdx = html.length;
  for (const needle of stopNeedles) {
    const idx = html.indexOf(needle, startIdx + startNeedle.length);
    if (idx !== -1 && idx < endIdx) endIdx = idx;
  }
  return html.slice(startIdx, endIdx);
}

/** 라일락 섹션의 첫 번째 표를 요일별 메뉴 구조로 바꾼다. */
function parseLilac(sectionHtml) {
  const tableMatch = sectionHtml.match(/<table[\s\S]*?<\/table>/i);
  if (!tableMatch) throw new Error("라일락 표를 찾지 못했습니다.");

  const rows = parseTable(tableMatch[0]);
  if (rows.length < 2) throw new Error("라일락 표의 행이 비정상적으로 적습니다.");

  const header = rows[0]; // ["구분", "Monday (11/30)", ...]
  const dayLabels = header.slice(1);
  const koreanDay = ["월", "화", "수", "목", "금", "토", "일"];

  const days = dayLabels.map((label, i) => {
    const dateMatch = label.match(/\(([^)]+)\)/);
    const dateText = dateMatch ? dateMatch[1] : "";
    return {
      label: `${koreanDay[i] || label}${dateText ? `(${dateText})` : ""}`,
      items: {}
    };
  });

  for (let r = 1; r < rows.length; r++) {
    const [category, ...values] = rows[r];
    if (!category) continue;
    values.forEach((value, i) => {
      if (days[i]) days[i].items[category] = value;
    });
  }

  return days;
}

/** "구분 | 메뉴 | 가격" 또는 "메뉴 | 가격" 형태의 표들을 섹션 이름별로 묶는다. */
function parsePriceSections(sectionHtml) {
  const headingRegex = /<h[2-5][^>]*>([\s\S]*?)<\/h[2-5]>|<strong[^>]*>([\s\S]*?)<\/strong>|<b>([\s\S]*?)<\/b>/gi;
  const tableRegex = /<table[\s\S]*?<\/table>/gi;

  // 제목(strong/b/h*)과 바로 뒤에 오는 표를 순서대로 짝짓는다.
  const headings = [];
  let hm;
  while ((hm = headingRegex.exec(sectionHtml)) !== null) {
    const text = stripTags(hm[1] || hm[2] || hm[3] || "").trim();
    if (text && text.length <= 20) headings.push({ index: hm.index, text });
  }

  const tables = [];
  let tm;
  while ((tm = tableRegex.exec(sectionHtml)) !== null) {
    tables.push({ index: tm.index, html: tm[0] });
  }

  const sections = [];
  for (const table of tables) {
    // 이 표보다 앞에 있는 제목 중 가장 가까운 것을 섹션 이름으로 쓴다.
    let name = null;
    for (const h of headings) {
      if (h.index < table.index) name = h.text;
      else break;
    }
    const rows = parseTable(table.html);
    if (rows.length < 2) continue;

    const header = rows[0].map((c) => c.replace(/\s/g, ""));
    const hasCategory = header[0] === "구분";
    const menuIdx = hasCategory ? (header.length >= 3 ? 1 : 0) : 0;
    const priceIdx = header.length - 1;

    const items = [];
    for (let r = 1; r < rows.length; r++) {
      const row = rows[r];
      const menu = row[menuIdx];
      const price = row[priceIdx];
      if (menu && price) items.push({ menu, price });
    }
    if (items.length) sections.push({ name: name || "메뉴", items });
  }
  return sections;
}

function extractHours(sectionHtml) {
  const m = stripTags(sectionHtml).match(/운영시간[:\s]*([0-9:~\s]+)/);
  return m ? m[1].trim() : null;
}

async function main() {
  const listHtml = await fetchText(BOARD_URL);
  const { no, url: postUrl } = findLatestPostUrl(listHtml);
  const postHtml = await fetchText(postUrl);

  const weekLabelMatch = stripTags(postHtml).match(/\d{4}\.\s*\d{1,2}\.\s*\d{1,2}\.?\([^)]+\)\s*~\s*\d{1,2}\.\s*\d{1,2}\.?\([^)]+\)/);

  const lilacSection = sliceSection(postHtml, "라일락", ["다래락", "타보로"]);
  const daeraerakSection = sliceSection(postHtml, "다래락", ["타보로"]);
  const tavoroSection = sliceSection(postHtml, "타보로", []);

  if (!lilacSection) throw new Error("본문에서 '라일락' 섹션을 찾지 못했습니다.");

  const stores = [];

  stores.push({
    id: "lilac",
    name: "라일락",
    location: "미래관 (한식레스토랑)",
    hours: extractHours(lilacSection),
    changesWeekly: true,
    days: parseLilac(lilacSection)
  });

  if (daeraerakSection) {
    stores.push({
      id: "daeraerak",
      name: "다래락",
      location: "학생식당",
      hours: extractHours(daeraerakSection),
      changesWeekly: false,
      sections: parsePriceSections(daeraerakSection)
    });
  }

  if (tavoroSection) {
    stores.push({
      id: "tavoro",
      name: "타보로",
      location: "장보고관",
      hours: extractHours(tavoroSection),
      changesWeekly: false,
      sections: parsePriceSections(tavoroSection)
    });
  }

  const data = {
    source: BOARD_URL,
    sourcePostNo: no,
    weekLabel: weekLabelMatch ? weekLabelMatch[0] : null,
    fetchedAt: new Date().toISOString(),
    stores
  };

  // 최소한의 정상성 검사: 라일락 5일치가 다 비어 있으면 실패로 간주한다.
  const lilacDays = data.stores.find((s) => s.id === "lilac").days;
  const nonEmptyDays = lilacDays.filter((d) => Object.keys(d.items).length > 0);
  if (nonEmptyDays.length === 0) {
    throw new Error("라일락 요일별 메뉴를 하나도 읽지 못했습니다. 파싱 로직 점검 필요.");
  }

  fs.mkdirSync(path.dirname(OUT_PATH), { recursive: true });
  fs.writeFileSync(OUT_PATH, JSON.stringify(data, null, 2) + "\n", "utf8");
  console.log(`menu.json 갱신 완료 (게시물 no=${no}, 라일락 ${nonEmptyDays.length}일치 확인됨)`);
}

main().catch((err) => {
  console.error("메뉴 갱신 실패:", err.message);
  console.error("기존 menu.json은 그대로 둡니다.");
  process.exit(1);
});
