
/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;
DROP TABLE IF EXISTS `trade_logs`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `trade_logs` (
  `trade_id` varchar(255) DEFAULT NULL,
  `player1_uuid` varchar(255) DEFAULT NULL,
  `player1_name` varchar(255) DEFAULT NULL,
  `player2_uuid` varchar(255) DEFAULT NULL,
  `player2_name` varchar(255) DEFAULT NULL,
  `player1_items` text,
  `player2_items` text,
  `player1_money` varchar(255) DEFAULT NULL,
  `player2_money` varchar(255) DEFAULT NULL,
  `player1_exp` varchar(255) DEFAULT NULL,
  `player2_exp` varchar(255) DEFAULT NULL,
  `money_tax_collected` varchar(255) DEFAULT NULL,
  `exp_tax_collected` varchar(255) DEFAULT NULL,
  `trade_time` varchar(255) DEFAULT NULL,
  `status` varchar(255) DEFAULT NULL,
  `cancel_reason` text,
  `id` varchar(255) NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `trade_logs` WRITE;
/*!40000 ALTER TABLE `trade_logs` DISABLE KEYS */;
INSERT INTO `trade_logs` VALUES ('3cad8bab-acd9-4355-8974-c0bb01666a99','1be1d020-0742-4942-8689-a5007b10587f','交易者甲','2b1efcad-f6ec-4e5d-bc67-ce3e6c5c5491','TradeProbeB','[\n  {\n    \"type\": \"DIAMOND_SWORD\",\n    \"amount\": 1,\n    \"displayName\": \"§b旧交易 § literal\",\n    \"lore\": [\n      \"§7旧说明\"\n    ],\n    \"enchantments\": {\n      \"sharpness\": 3\n    },\n    \"durability\": 1524,\n    \"maxDurability\": 1561,\n    \"customModelData\": 3027,\n    \"unbreakable\": false\n  },\n  {\n    \"type\": \"PURPLE_SHULKER_BOX\",\n    \"amount\": 1,\n    \"durability\": 0,\n    \"maxDurability\": 0,\n    \"unbreakable\": false\n  }\n]','[\n  {\n    \"type\": \"CYAN_STAINED_GLASS_PANE\",\n    \"amount\": 19,\n    \"durability\": 0,\n    \"maxDurability\": 0,\n    \"unbreakable\": false\n  }\n]','32.5','12.25','123','456','2.75','3000000007','1790000000000','COMPLETED',NULL,'3cad8bab-acd9-4355-8974-c0bb01666a99');
/*!40000 ALTER TABLE `trade_logs` ENABLE KEYS */;
UNLOCK TABLES;
DROP TABLE IF EXISTS `trade_pending_returns`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `trade_pending_returns` (
  `owner_uuid` varchar(255) DEFAULT NULL,
  `items` longtext,
  `stack_count` varchar(255) DEFAULT NULL,
  `created_at` varchar(255) DEFAULT NULL,
  `delivery_token` varchar(255) DEFAULT NULL,
  `after_delivery` longtext,
  `id` varchar(255) NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `trade_pending_returns` WRITE;
/*!40000 ALTER TABLE `trade_pending_returns` DISABLE KEYS */;
INSERT INTO `trade_pending_returns` VALUES ('1be1d020-0742-4942-8689-a5007b10587f','items:\n- ==: org.bukkit.inventory.ItemStack\n  DataVersion: 4671\n  id: minecraft:diamond_sword\n  count: 1\n  components:\n    minecraft:lore: \'[{color:\"gray\",text:\"旧说明\"}]\'\n    minecraft:enchantments: \'{\"minecraft:sharpness\":3}\'\n    minecraft:custom_name: \'{color:\"aqua\",text:\"旧交易 § literal\"}\'\n    minecraft:custom_model_data: \'{flags:[1b],floats:[3027.0f],strings:[\"legacy-probe\"]}\'\n    minecraft:custom_data: \'{PublicBukkitValues:{\"trade_probe:origin\":\"旧数据\"}}\'\n    minecraft:damage: \'37\'\n  schema_version: 1\n- ==: org.bukkit.inventory.ItemStack\n  DataVersion: 4671\n  id: minecraft:purple_shulker_box\n  count: 1\n  components:\n    minecraft:container: \'[{item:{count:11,id:\"minecraft:emerald\"},slot:5}]\'\n  schema_version: 1\n','2','1790000000000',NULL,NULL,'3cad8bab-acd9-4355-8974-c0bb01666a99:1be1d020-0742-4942-8689-a5007b10587f'),('2b1efcad-f6ec-4e5d-bc67-ce3e6c5c5491','','2','1790000000000','claimed|b991f913-7c7b-4a5e-83a1-e41ab292342e|1790000000000|legacy-probe','items:\n- ==: org.bukkit.inventory.ItemStack\n  DataVersion: 4671\n  id: minecraft:diamond_sword\n  count: 1\n  components:\n    minecraft:lore: \'[{color:\"gray\",text:\"旧说明\"}]\'\n    minecraft:enchantments: \'{\"minecraft:sharpness\":3}\'\n    minecraft:custom_name: \'{color:\"aqua\",text:\"旧交易 § literal\"}\'\n    minecraft:custom_model_data: \'{flags:[1b],floats:[3027.0f],strings:[\"legacy-probe\"]}\'\n    minecraft:custom_data: \'{PublicBukkitValues:{\"trade_probe:origin\":\"旧数据\"}}\'\n    minecraft:damage: \'37\'\n  schema_version: 1\n- ==: org.bukkit.inventory.ItemStack\n  DataVersion: 4671\n  id: minecraft:purple_shulker_box\n  count: 1\n  components:\n    minecraft:container: \'[{item:{count:11,id:\"minecraft:emerald\"},slot:5}]\'\n  schema_version: 1\n','3cad8bab-acd9-4355-8974-c0bb01666a99:2b1efcad-f6ec-4e5d-bc67-ce3e6c5c5491'),('2b1efcad-f6ec-4e5d-bc67-ce3e6c5c5491','items:\n- ==: org.bukkit.inventory.ItemStack\n  DataVersion: 4671\n  id: minecraft:cyan_stained_glass_pane\n  count: 19\n  schema_version: 1\n','1','1790000000000',NULL,NULL,'e703d1d6-96c6-460b-baf0-913bdaa5de4a');
/*!40000 ALTER TABLE `trade_pending_returns` ENABLE KEYS */;
UNLOCK TABLES;
DROP TABLE IF EXISTS `trade_player_settings`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `trade_player_settings` (
  `player_uuid` varchar(255) DEFAULT NULL,
  `player_name` varchar(255) DEFAULT NULL,
  `trade_enabled` varchar(255) DEFAULT NULL,
  `blocked_players` text,
  `total_trades` varchar(255) DEFAULT NULL,
  `total_money_traded` varchar(255) DEFAULT NULL,
  `total_exp_traded` varchar(255) DEFAULT NULL,
  `last_trade_time` varchar(255) DEFAULT NULL,
  `id` varchar(255) NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `trade_player_settings` WRITE;
/*!40000 ALTER TABLE `trade_player_settings` DISABLE KEYS */;
INSERT INTO `trade_player_settings` VALUES ('1be1d020-0742-4942-8689-a5007b10587f','交易者甲','0','[\"2b1efcad-f6ec-4e5d-bc67-ce3e6c5c5491\"]','7','32.5','3000000007','1790000000000','1be1d020-0742-4942-8689-a5007b10587f');
/*!40000 ALTER TABLE `trade_player_settings` ENABLE KEYS */;
UNLOCK TABLES;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

