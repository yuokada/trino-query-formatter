# Repository Guidelines

## プロジェクト構成

- Java 17、Quarkus、Picocli を使う Trino SQL 向け CLI です。実装は `src/main/java/io/github/yuokada/` にあります。入口は `EntryCommand.java`、CLI の引数と入出力は `subcommand/`、整形・解析ロジックは `core/`、公開 API は `api/`、設定の読み込みは `config/` を参照してください。
- テストは `src/test/java/`、サンプル SQL は `src/main/resources/queries/`、整形後の期待値は `src/test/resources/queries/expected/` にあります。整形仕様は `docs/formatting-rules-ja.md`、JMH ベンチマークは `benchmarks/` を参照してください。

## ビルドとローカル実行

JDK 17 と Maven Wrapper を使い、リポジトリのルートで実行してください。

- `./mvnw validate` で Checkstyle を実行します。
- `./mvnw test` で通常のテストを実行し、`./mvnw verify` で Maven の検証フェーズまで実行します。
- `./mvnw package` で依存関係込みの JAR を `target/` に生成します。例えば `java -jar target/trino-query-formatter-1.0.0-SNAPSHOT.jar format src/main/resources/queries/query1.sql` で整形を確認できます。
- `./mvnw compile quarkus:dev` で Quarkus の開発モードを起動します。

## コーディング規約

Java は既存コードに合わせて 4 スペースでインデントします。クラス名は `QueryAnalyzer` のように UpperCamelCase、メソッド名と変数名は lowerCamelCase、パッケージ名は小文字にします。ワイルドカードや未使用の import を避け、行長は原則 120 文字以内にします。Javadoc、空白、命名の詳細は `config/checkstyle/checkstyle.xml` に従ってください。

## テスト

- JUnit 5 を使い、実装に対応するパッケージに `*Test.java` を置きます。個別実行は `./mvnw test -Dtest=QueryAnalyzerTest` を使います。
- 整形結果を意図的に変えた場合は、`UPDATE_GOLDEN=true ./mvnw test -Dtest=GoldenFormatTest` で期待値を更新し、SQL の差分を確認してください。
- Trino に対するリモート検証を変更した場合は、Docker を起動して `./mvnw test -Pcontainer-tests` を実行してください。

## コミットとプルリクエスト

Git worktree を追加するときは、リポジトリのルート直下にある `wt/` に作成してください。例として、ルートから `git worktree add wt/feature-name feature-name` を実行すると、既存の `feature-name` ブランチを展開できます。

コミット件名は、履歴にある `Add project config file support` のように短い英語の命令形で書きます。PR には変更目的、影響範囲、実行したテスト、関連 Issue があればそのリンクを記載してください。CLI の挙動を変える場合は実行コマンドと出力例を添え、マージ前に GitHub Actions の Maven チェックが通ることを確認してください。
