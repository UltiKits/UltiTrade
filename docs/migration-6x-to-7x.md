# Upgrading UltiTrade from 6.x to 7.x

## Before upgrading

- Finish active trades. Back up the module's database or JSON files and the corresponding player
  data together. To roll back, restore the same set of pre-upgrade backups; do not mix snapshots or
  assume older servers can read items saved by newer ones.
- Where earlier versions left pending item returns whose delivery tokens were recorded in player
  data, have players claim those items on the original server before upgrading, or reconcile the
  pending rows and player data there first. On a different server, a missing player marker does not
  prove that the items were never delivered.

## Known limitations

- If another plugin cancels an `ItemSpawnEvent` for overflow from a full inventory, the returned
  stake can disappear. This affects 6.x as well. UltiTrade respects the veto and retains the ordinary
  drop-at-feet behavior when the event is not cancelled. Framework-managed unload returns have the
  same limitation ([UltiTools-Reborn #1215](https://github.com/UltiKits/UltiTools-Reborn/issues/1215)).
- Normal pending item collection is unchanged. On a failed claim the existing rollback removes
  the same kind and quantity of items, not the specific slots that received them. Whether a failed
  claim can undo the wrong slot or affect the total has not been verified with a fault-injection
  comparison; do not assume the slots return to their original layout.
