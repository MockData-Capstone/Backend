<?php

/** zipfit DB 관리 화면: 왼쪽 목록을 DB > 테이블 > 컬럼 트리로 바꾸고, 데이터 편집 기능을 찾기 쉽게 한다.
*
* - 트리: 테이블을 펼치면 컬럼(타입, PK, FK, NOT NULL)이 보인다. 테이블 이름은 데이터, 컬럼 이름은 그 컬럼 정렬로 연다.
* - 검색 칸: 테이블 이름과 컬럼 이름을 함께 찾는다.
* - 데이터 화면: 값을 더블클릭하면 바로 수정(Adminer의 Ctrl+클릭과 같음), 위쪽에 편집 기능 안내를 띄운다.
*/
class ZipfitTree extends Adminer\Plugin {

	/** 현재 스키마의 컬럼을 쿼리 한 번으로 가져온다: [테이블 => [[이름, 타입, not null, pk, fk 대상], ...]] */
	private function columns() {
		$ns = (($_GET['ns'] ?? '') != '' ? $_GET['ns'] : 'public');
		$rows = Adminer\get_rows("SELECT c.relname AS t, a.attname AS c, format_type(a.atttypid, a.atttypmod) AS type, a.attnotnull AS nn,
			EXISTS (SELECT 1 FROM pg_constraint p WHERE p.conrelid = c.oid AND p.contype = 'p' AND a.attnum = ANY (p.conkey)) AS pk,
			(SELECT f.confrelid::regclass::text FROM pg_constraint f WHERE f.conrelid = c.oid AND f.contype = 'f' AND a.attnum = ANY (f.conkey) LIMIT 1) AS fk
			FROM pg_class c
			JOIN pg_namespace n ON n.oid = c.relnamespace
			JOIN pg_attribute a ON a.attrelid = c.oid
			WHERE n.nspname = " . Adminer\q($ns) . " AND c.relkind IN ('r', 'p', 'v', 'm') AND a.attnum > 0 AND NOT a.attisdropped
			ORDER BY c.relname, a.attnum");
		$return = array();
		foreach ((array) $rows as $row) {
			// pgsql 확장은 't'/'f', PDO는 true/false로 돌려준다
			foreach (array('nn', 'pk') as $key) {
				$row[$key] = in_array($row[$key], array('t', true, 1, '1'), true);
			}
			// 트리 폭에 맞게 긴 타입 이름을 줄인다
			$row['type'] = strtr($row['type'], array(
				'timestamp(6) with time zone' => 'timestamptz',
				'timestamp(6) without time zone' => 'timestamp',
				'timestamp with time zone' => 'timestamptz',
				'timestamp without time zone' => 'timestamp',
				'character varying' => 'varchar',
				'double precision' => 'double',
			));
			$return[$row['t']][] = $row;
		}
		return $return;
	}

	function tablesPrint($tables) {
		$columns = $this->columns();
		$current = (string) ($_GET['select'] ?? $_GET['edit'] ?? '');
		echo "<div id='zt'>\n";
		echo "<input id='zt-filter' type='search' placeholder='테이블이나 컬럼 이름으로 찾기' autocomplete='off'>\n";
		echo "<div class='zt-db'><span class='zt-ico zt-ico-db'></span>" . Adminer\h(Adminer\DB) . " <small>" . count($tables) . "개 테이블</small></div>\n";
		// id='tables'는 쓰지 않는다: 테마(pepa-linha)가 그 id를 절대 위치·오른쪽 정렬로 꾸며서 트리가 깨진다.
		echo "<ul class='zt-tables'>\n";
		foreach ($tables as $table => $status) {
			$table = "$table";
			$select = Adminer\h(Adminer\ME) . 'select=' . urlencode($table);
			$open = ($table === $current ? ' open' : '');
			echo "<li data-name='" . Adminer\h(strtolower($table)) . "'><details$open><summary>";
			echo "<a href='$select' class='zt-table" . ($open ? " active" : "") . "' title='데이터 보기'>" . Adminer\h($table) . "</a>";
			echo " <a href='" . Adminer\h(Adminer\ME) . 'table=' . urlencode($table) . "' class='zt-struct' title='구조 보기'>구조</a>";
			echo "</summary>\n<ul class='zt-cols'>\n";
			foreach ((array) $columns[$table] as $col) {
				$badges = ($col['pk'] ? "<b class='zt-pk'>PK</b>" : '')
					. ($col['fk'] != '' ? "<b class='zt-fk' title='" . Adminer\h($col['fk']) . " 참조'>FK</b>" : '')
					. ($col['nn'] && !$col['pk'] ?"<b class='zt-nn' title='비울 수 없음'>필수</b>" : '');
				echo "<li data-name='" . Adminer\h(strtolower($col['c'])) . "'><a href='$select&amp;order%5B0%5D=" . urlencode($col['c']) . "' title='이 컬럼으로 정렬해서 보기'>"
					. Adminer\h($col['c']) . "</a> <span class='zt-type'>" . Adminer\h($col['type']) . "</span>$badges</li>\n";
			}
			echo "</ul></details></li>\n";
		}
		echo "</ul></div>\n";
		echo Adminer\script(<<<'JS'
(function () {
	const input = qs('#zt-filter');
	const items = qsa('#zt .zt-tables > li');
	const active = qs('#zt .zt-table.active');
	if (active) active.scrollIntoView({ block: 'center' });
	try { input.value = sessionStorage.getItem('zt-filter') || ''; } catch (e) {}
	function apply() {
		const q = input.value.trim().toLowerCase();
		try { sessionStorage.setItem('zt-filter', q); } catch (e) {}
		for (const li of items) {
			const details = li.querySelector('details');
			const tableHit = !q || li.dataset.name.includes(q);
			let colHit = false;
			for (const col of li.querySelectorAll('.zt-cols li')) {
				const hit = q && col.dataset.name.includes(q);
				col.classList.toggle('zt-hit', !!hit);
				colHit = colHit || hit;
			}
			li.hidden = !(tableHit || colHit);
			if (q && colHit) details.open = true;
		}
	}
	input.addEventListener('input', apply);
	if (input.value) apply();
})();
JS
		);
		return true; // 기본 테이블 목록은 그리지 않는다
	}

	function head($dark = null) {
		?>
<style<?php echo Adminer\nonce(); ?>>
/* 트리는 왼쪽 메뉴 안에서 흐르고, 메뉴(zipfit.css)가 통째로 스크롤된다 */
#zt { padding: 14px 20px 0; text-align: left; font-size: 14px; }
#zt a { float: none; padding: 0; display: inline; background: none; color: #1f2a24; }
#zt a:hover { color: #2e8b5f; text-decoration: none; }
#zt-filter { width: 100%; box-sizing: border-box; padding: 8px 12px; margin-bottom: 12px; border: 1px solid #cfd8d2; border-radius: 8px; background: #f6f7f4; }
#zt-filter:focus { background: #fff; }
.zt-db { font-weight: 700; margin: 2px 0 8px; color: #1d4d37; }
.zt-db small { font-weight: 400; color: #6b746e; margin-left: 4px; }
.zt-ico-db { display: inline-block; width: .75em; height: .85em; margin-right: .45em; border: 2px solid #2e8b5f; border-radius: 50% / 22%; vertical-align: -1px; }
#zt ul.zt-tables { list-style: none; margin: 0; padding: 0 0 0 6px; border-left: 1px solid #e3e8e4; }
#zt ul.zt-tables > li { margin: 0; padding: 0; white-space: nowrap; }
#zt summary { cursor: pointer; padding: 4px 6px; border-radius: 6px; }
#zt summary:hover { background: #f1f7f3; }
#zt summary::marker { color: #9fb3a8; }
#zt .zt-table.active { font-weight: 700; color: #1d4d37; }
#zt details[open] > summary { background: #eef5f0; }
#zt .zt-struct { font-size: 12px; color: #8b948e; margin-left: .4em; visibility: hidden; }
#zt summary:hover .zt-struct { visibility: visible; }
#zt ul.zt-cols { list-style: none; margin: 2px 0 8px 14px; padding: 0 0 0 10px; border-left: 1px dashed #d5ddd8; font-size: 13px; }
#zt ul.zt-cols li { padding: 2px 0; white-space: normal; }
#zt ul.zt-cols li.zt-hit > a { background: #fff1a8; border-radius: 3px; }
#zt .zt-type { color: #8b948e; font-size: 12px; margin-left: 2px; }
#zt b.zt-pk, #zt b.zt-fk, #zt b.zt-nn { font-size: 72%; font-weight: bold; padding: 0 .35em; margin-left: .3em; border-radius: 3px; }
#zt b.zt-pk { background: #e8d27a; color: #4a3b00; }
#zt b.zt-fk { background: #bcd6f5; color: #0f3768; }
#zt b.zt-nn { background: #e9ecea; color: #555; }
.zt-tip { margin: 14px 0 6px; padding: 10px 16px; max-width: 900px; white-space: normal; background: #fff; border: 1px solid #dfe5e1; border-left: 4px solid #2e8b5f; border-radius: 8px; line-height: 1.7; font-size: 14px; }
.zt-tip p { margin: 2px 0; }
.zt-tip b { color: #1d4d37; }
/* 팀 계정(zipfit_team)으로는 어차피 안 되는 구조 변경·관리 버튼은 숨긴다 (구조는 코드가 관리) */
#menu a[href*="create="], #content a[href*="create="], #content a[href*="&indexes="], #content a[href*="&foreign="], #content a[href*="&trigger="],
#content input[name="truncate"], #content input[name="drop"], #content input[name="optimize"], #content input[name="check"],
#content input[name="repair"], #content input[name="analyze"], #content input[name="vacuum"], #content input[name="copy"], #content input[name="move"] { display: none !important; }
</style>
<?php
		echo Adminer\script(<<<'JS'
document.addEventListener('DOMContentLoaded', function () {
	const grid = qs('table.checkable');
	if (!grid || !/[?&]select=/.test(location.search)) return;
	// 데이터 화면 위쪽에 편집 방법 안내
	const tip = document.createElement('div');
	tip.className = 'zt-tip';
	tip.innerHTML = '<p>값을 <b>더블클릭</b>하면 그 자리에서 고칠 수 있어요. 고친 뒤 아래 [저장]을 눌러 주세요.</p>'
		+ '<p>여러 행을 한 번에 바꾸려면 왼쪽에서 체크한 뒤 아래 [편집], [복제], [삭제] 중 하나를 눌러요.</p>'
		+ '<p>새 행은 위쪽 [항목 만들기]로 추가하고, CSV 파일로 여러 행을 넣을 때는 아래 [가져 오기]를 써요.'
		+ ' 지금 보이는 데이터는 아래 [내보내기]로 CSV나 JSON 파일로 받을 수 있어요.</p>'
		+ '<p>조건으로 찾고 싶으면 위쪽 [검색]을 펼쳐서 입력하면 돼요.</p>';
	const form = grid.closest('form');
	form.parentNode.insertBefore(tip, form);
	// 더블클릭을 Adminer의 Ctrl+클릭(값 바로 수정)으로 넘긴다
	grid.addEventListener('dblclick', function (event) {
		const td = event.target.closest('td');
		if (!td || td.querySelector('input, textarea, select') || !td.closest('tbody')) return;
		td.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true, ctrlKey: true, metaKey: true }));
	});
});
JS
		);
	}
}

return new ZipfitTree();
