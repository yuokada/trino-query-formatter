# HiveQL 整形の実装計画 — ANTLR 4

Hive 4 向けの `.g4` から Java パーサーを生成する案。構文木で整形位置を決め、元トークンから出力して Hive 固有構文、引用、コメントを保持する。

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

1. **文法とビルドを固定する。** `grammars-v4` の Hive 4 lexer／parser を特定コミットから取り込み、出典、ライセンス、NOTICE、ローカル変更を記録する。Maven の `generate-sources` で Java を生成し、Trino と ANTLR ランタイムを共有できる組み合わせを検証する。生成コードは手編集しない。
2. **字句と構文の処理を実装する。** 元の文字列とコメント・ヒントのトークンを保持する。字句・構文エラーを収集し、入力全体を検証してから整形する。文区切りも字句トークンから判断する。
3. **整形器を実装する。** 構文木を使い、句、ネスト、カンマの前後の空白と改行を決める。それ以外のトークンは元の順序と表記を維持し、大小文字の変換は構文上のキーワードに限る。
4. **段階的に構文を追加する。** 最初に SELECT、CTE、JOIN、サブクエリ、`LATERAL VIEW EXPLODE`、パーティション付き `INSERT OVERWRITE` を試す。DDL や複数テーブルへの INSERT は専用の整形ルールとフィクスチャが揃ってから対応範囲に含める。

## 採用判断

必須の Hive 固有構文と原文の保持を共通フィクスチャで確認する。文法が受理する構文とリリースで整形を保証する構文は README に明記する。文法の更新手順と整形ルールの保守コストも比較材料にする。

## 受け入れ条件

- 両案で同じフィクスチャを使う。基本 SELECT、CTE、結合、サブクエリ、`LATERAL VIEW EXPLODE`、`INSERT OVERWRITE … PARTITION`、`STORED AS` 付き DDL を個別に記録する。Hive 固有構文の採用必須範囲は、この結果と実利用サンプルを基に決める。
- コメント・ヒント、バッククォート識別子、エスケープと空白を含むリテラル、複数文、不正構文を検証する。整形結果の再パース、2 回目の出力の一致、`upper|lower|keep`、インデント幅を確認する。
- CLI のファイル・標準入力・ディレクトリの経路、`--check` と `--diff` の終了コード、方言省略時の Trino ゴールデンテストを確認する。
- JDK 17 で `./mvnw verify` を実行する。JAR のサイズと起動時の影響を計測し、既存の Quarkus ネイティブビルドも確認する。

## 参照資料

- [HiveLexer.g4](https://github.com/antlr/grammars-v4/blob/master/sql/hive/v4/HiveLexer.g4)
- [HiveParser.g4](https://github.com/antlr/grammars-v4/blob/master/sql/hive/v4/HiveParser.g4)
