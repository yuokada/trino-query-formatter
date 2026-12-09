# HiveQL 整形の実装計画 — Apache Calcite

Apache Calcite の SQL パーサーとプリティプリンターを使う案。クエリ中心の用途で HiveQL の必要な構文をカバーできるか検証する。

## 共通の CLI 仕様

- `format --dialect <trino|hive>` を追加する。既定値は `trino`。拡張子や構文からの自動判定と、パース失敗時の方言切り替えは行わない。
- ファイル、標準入力、`--output`、`--check`、`--diff` で同じ方言選択を使う。`--dir` は Hive モードで `.sql` と `.hql` を対象にし、既存の除外・集計ルールを維持する。
- `FormatterApi`、JSON-RPC、`analyze` の既存の公開動作を維持する。方言分岐を `Format` の各入出力経路で重複させない。
- Trino のファイル入力、標準入力、`;` と `\G` の既存動作を維持する。Hive モードではセミコロン区切りと区切り文字のない末尾文を扱い、文字列・識別子・コメント中のセミコロンを区切りにしない。
- Hive の構文エラーは入力元・行・列を stderr に出して終了コード 2 とする。無効な文を整形済みとして出力しない。

```bash
trino-query-formatter format --dialect hive query.hql
trino-query-formatter format --dialect hive --dir queries --check
```

## 実装手順

1. **構文の試作。** `calcite-core` の `SqlParser` に引用・識別子の大小文字を設定し、共通フィクスチャを試す。必要なら `calcite-babel` のパーサーファクトリも比較する。入力側で受理できる構文はパーサーが決め、`HiveSqlDialect` は Hive 向け出力に使う。
2. **出力と原文保持。** `SqlPrettyWriter` に Hive 方言、インデント幅、キーワード大小文字を設定する。コメント・ヒントは入力の字句位置に基づいて保持する。引用、リテラル、`--keyword-case keep` の保持を試作で確認する。
3. **CLI と統合。** 採用範囲を確定してから、方言選択と文分割を既存 CLI に組み込む。整形結果を再パースして構造を比較し、元の SQL と等価に出力できない場合はエラーとする。

## 採用判断

必須の構文が受理され、コメント・ヒントと SQL の意味を保持できれば採用する。必須構文のために Calcite の文法拡張が必要な場合は、その保守範囲と ANTLR 案の整形器実装を比較する。Calcite の対応外だった構文は試作結果に列挙する。

## 受け入れ条件

- 両案で同じフィクスチャを使う。基本 SELECT、CTE、結合、サブクエリ、`LATERAL VIEW EXPLODE`、`INSERT OVERWRITE … PARTITION`、`STORED AS` 付き DDL を個別に記録する。Hive 固有構文の採用必須範囲は、この結果と実利用サンプルを基に決める。
- コメント・ヒント、バッククォート識別子、エスケープと空白を含むリテラル、複数文、不正構文を検証する。整形結果の再パース、2 回目の出力の一致、`upper|lower|keep`、インデント幅を確認する。
- CLI のファイル・標準入力・ディレクトリの経路、`--check` と `--diff` の終了コード、方言省略時の Trino ゴールデンテストを確認する。
- JDK 17 で `./mvnw verify` を実行する。JAR のサイズと起動時の影響を計測し、既存の Quarkus ネイティブビルドも確認する。

## 参照資料

- [Apache Calcite のパーサー設定](https://calcite.apache.org/javadocAggregate/org/apache/calcite/sql/parser/SqlParser.Config.html)
- [HiveSqlDialect](https://calcite.apache.org/javadocAggregate/org/apache/calcite/sql/dialect/HiveSqlDialect.html)
- [SqlPrettyWriter](https://calcite.apache.org/javadocAggregate/org/apache/calcite/sql/pretty/SqlPrettyWriter.html)
