package com.ultikits.plugins.trade.entity;

import com.ultikits.ultitools.abstracts.data.BaseDataEntity;
import com.ultikits.ultitools.annotations.Column;
import com.ultikits.ultitools.annotations.Table;

import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/**
 * Active escrow snapshots and items kept for delivery when a trade ends.
 * Active IDs use the prefix {@code stake_} before the session and owner. On crash recovery the
 * ID stays unchanged so operators can distinguish automatic returns from held hand-overs.
 * <p>
 * A cancelled trade first saves each offline side's stake for its original owner. Only if saving
 * fails and the owner's real last position is unavailable does the stake go to the original
 * initiator instead, saved here if also offline (UltiTools-Reborn#655). One row holds one source participant's stake;
 * ownerUuid identifies its recipient, who need not be the original staker.
 * <p>
 * The stacks are stored with Bukkit's own item serialization, the form a {@code YamlConfiguration}
 * writes for an {@code ItemStack} and reads back into one. The trade log's {@code SerializedItemStack}
 * is a display summary with no way back to an {@code ItemStack}, so it cannot be used here.
 *
 * @author wisdomme
 */
@Data
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
@Table("trade_pending_returns")
public class PendingStakeReturn extends BaseDataEntity<String> {

    /** The UUID of the recipient for whom these items are kept. */
    @Column("owner_uuid")
    private String ownerUuid;

    /**
     * The staked stacks, as YAML under the key {@code items} (a list of item stacks). LONGTEXT, not
     * TEXT: the framework writes the type into {@code CREATE TABLE} verbatim, and MySQL's TEXT holds
     * 65,535 bytes, less than a stake of written books or filled shulker boxes; SQLite reads LONGTEXT
     * as text.
     */
    @Column(value = "items", type = "LONGTEXT")
    private String items;

    /**
     * How many stacks {@link #items} holds, for an operator reading the table directly. A join claims
     * an entry by replacing {@link #items} with the part that did not fit, and removes it once that is
     * empty (UltiKits/UltiTrade#55).
     */
    @Column("stack_count")
    private int stackCount;

    /** When the stake was saved, in epoch milliseconds. */
    @Column("created_at")
    private long createdAt;

    /**
     * The hand-over state (maintainer decision of 2026-10-04, UltiKits/UltiTrade#55). {@code null}: unclaimed,
     * a join may hand the entry over. {@code claimed|<claim id>|<epoch ms>|<server>}: CLAIMED by a hand-over
     * that was not confirmed yet; a join never hands it over, and {@code /trade pending} resolves it.
     * {@code stake|<server UUID>}: active escrow, only the originating server may release it. Any other
     * value: a token written by a build before UltiKits/UltiTrade#55, settled from the player's data at their
     * next join. The column keeps its old name because the framework never adds a column to an existing table.
     */
    @Column("delivery_token")
    private String deliveryToken;

    /**
     * While CLAIMED: the stacks that hand-over gave, in the form of {@link #items} ({@link #items} is then
     * empty). After them, a settlement keeps what was agreed under the key {@code trade}, and a hand-over to somebody
     * else than the original owner puts {@code hand-over: true}. On a legacy token row: the stacks that stay listed
     * once that earlier hand-over is confirmed.
     */
    @Column(value = "after_delivery", type = "LONGTEXT")
    private String afterDelivery;
}
