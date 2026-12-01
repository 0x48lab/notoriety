# Feature Specification: Server ID for Multi-Server DB

**Feature Branch**: `016-server-id`
**Created**: 2026-04-09
**Status**: Draft
**Input**: 座標系テーブルにserver_idカラムを追加し、Velocity環境で複数サーバーが同一DBを共有する際にサーバー固有データが混在しないようにする。

## User Scenarios & Testing

### User Story 1 - 単一サーバー後方互換（Priority: P1）

既存の単一サーバー環境で、server_id追加後も全機能が従来通り動作する。config.ymlにserver.idが未設定の場合、デフォルト値"default"が使用される。

**Why this priority**: 既存環境を壊さない。

**Independent Test**: config.yml変更なしでサーバー起動→領地確保・ブロック設置・保護エリア作成が正常動作。

**Acceptance Scenarios**:

1. **Given** config.ymlにserver.idが未設定, **When** サーバーを起動する, **Then** server_id="default"として全座標系テーブルが正常動作する
2. **Given** 既存DBに旧スキーマのデータが存在, **When** プラグインを更新して起動する, **Then** マイグレーションで既存データにserver_id="default"が付与される
3. **Given** 単一サーバー環境, **When** 領地を確保・ブロックを設置する, **Then** 従来と同じ動作でserver_id="default"が自動的に設定される

---

### User Story 2 - マルチサーバーデータ分離（Priority: P1）

2台のサーバーが同一MySQLを共有する環境で、各サーバーの領地・所有権・保護エリアが混在せず、それぞれ独立して管理される。

**Why this priority**: Velocity対応の前提条件。

**Independent Test**: server_idが異なる2台のサーバーで同じMySQLに接続→各サーバーで領地確保→互いのデータが見えないことを確認。

**Acceptance Scenarios**:

1. **Given** サーバーA(server_id=lobby)とサーバーB(server_id=survival)が同一MySQLに接続, **When** サーバーAで領地を確保する, **Then** サーバーBではその領地が存在しない
2. **Given** 同一DB環境, **When** サーバーAでブロックに所有権を設定する, **Then** サーバーBでは同座標のブロックに所有権がない
3. **Given** 同一DB環境, **When** サーバーAで保護エリアを作成する, **Then** サーバーBではそのエリアが存在しない
4. **Given** 同一DB環境, **When** サーバーAでギルドを作成する, **Then** サーバーBでもそのギルドが表示される（ギルドは共有）

---

### User Story 3 - 同一ギルドが複数サーバーに別々の領地（Priority: P2）

同じギルドが各サーバーで異なる領地を確保でき、ギルド拠点もサーバーごとに設定できる。

**Why this priority**: マルチサーバーの本来のユースケース。

**Independent Test**: ギルド"BC"がサーバーAで3チャンク、サーバーBで5チャンクの領地を持てることを確認。

**Acceptance Scenarios**:

1. **Given** ギルド"BC"がサーバーAで領地を確保済み, **When** サーバーBで同じギルドが領地を確保する, **Then** 両サーバーで独立した領地が管理される
2. **Given** ギルド"BC"がサーバーAに拠点を設定, **When** サーバーBで /guild base set を実行する, **Then** サーバーBに別の拠点が設定される（Aの拠点は影響なし）

---

### Edge Cases

- server_idに使用できる文字: 英数字とハイフン、アンダースコアのみ（1-32文字）
- server_idが空文字の場合はエラーログを出して"default"にフォールバック
- 同じserver_idで2台のサーバーが同時起動した場合の警告（検知は困難だがログで注意喚起）
- マイグレーション中にサーバーがクラッシュした場合、次回起動時に再実行される

## Requirements

### Functional Requirements

- **FR-001**: config.ymlに`server.id`設定を追加し、デフォルト値は"default"
- **FR-002**: 座標系テーブルに`server_id`カラム（VARCHAR(32), NOT NULL, DEFAULT 'default'）を追加
- **FR-003**: 既存データのマイグレーションで全行にserver_id="default"を設定
- **FR-004**: 全座標系Repositoryのクエリに`WHERE server_id = ?`条件を追加
- **FR-007**: 既存ユニークインデックスをserver_idを含む複合インデックスに変更する（例: block_ownershipの `(world, x, y, z)` → `(server_id, world, x, y, z)`）。マイグレーションでDROP→再作成
- **FR-005**: ギルド関連テーブル（guilds, guild_memberships等）にはserver_idを追加しない（全サーバー共有）
- **FR-006**: プレイヤーデータ（player_data, player_trust等）にもserver_idを追加しない（全サーバー共有）

### 対象テーブル

| テーブル | server_id | 理由 |
|---|---|---|
| block_ownership | 追加 | 座標がサーバー固有 |
| guild_territories | 追加 | 領地がサーバー固有 |
| territory_chunks | 追加 | チャンクがサーバー固有 |
| guild_bases | 追加 | 拠点座標がサーバー固有 |
| protected_zones | 追加 | 保護エリアがサーバー固有 |

### 非対象テーブル（共有）

| テーブル | 理由 |
|---|---|
| guilds | ギルドは全サーバー共通 |
| guild_memberships | メンバーシップは全サーバー共通 |
| guild_invitations | 招待は全サーバー共通 |
| guild_applications | 申請は全サーバー共通 |
| player_data | プレイヤーデータは全サーバー共通 |
| player_trust | 信頼関係は全サーバー共通 |
| crime_history | 犯罪履歴は全サーバー共通 |
| player_chat_settings | チャット設定は全サーバー共通 |
| player_achievements | 実績は全サーバー共通 |

### Key Entities

- **ServerConfig**: config.ymlから読み取るサーバー識別子。serverId（String, 1-32文字, デフォルト"default"）

## Success Criteria

### Measurable Outcomes

- **SC-001**: 単一サーバー環境で全機能がリグレッションなく動作する
- **SC-002**: 2台のサーバーが同一DBを共有し、領地データが混在しない
- **SC-003**: 既存DBのマイグレーションが正常完了し、既存データにserver_id="default"が付与される
- **SC-004**: ギルドデータは両サーバーで共有される

## Clarifications

### Session 2026-04-09

- Q: 既存ユニークインデックスにserver_idを含めるか？ → A: ユニークインデックスを (server_id, world, x, y, z) に変更。マイグレーションでDROP→再作成する。

## Assumptions

- SQLiteでもMySQLでも同じマイグレーションロジックが動作する
- マイグレーションはプラグイン起動時に自動実行される
- server_idは起動時に固定され、稼働中に変更されない

## Out of Scope

- Velocity側プラグインの実装
- サーバー間のリアルタイムキャッシュ同期
- server_idの自動検出（手動設定のみ）
- bounty_signs.yml のserver_id対応（YAMLファイルはサーバーごとに別ファイル）
