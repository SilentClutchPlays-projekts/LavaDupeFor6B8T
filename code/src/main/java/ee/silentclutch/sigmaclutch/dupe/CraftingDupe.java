package ee.silentclutch.sigmaclutch.dupe;
import com.google.gson.JsonObject;
import ee.silentclutch.sigmaclutch.config.JsonFiles;
import ee.silentclutch.sigmaclutch.core.DupeCoordinator;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
public final class CraftingDupe implements Listener {
 private record Session(UUID itemId,long expiresAt,int clicks,long generation){}
 private final JavaPlugin plugin; private final DupeCoordinator coordinator; private final Map<UUID,Session> sessions=new HashMap<>();
 private final int chance,minClicks,maxClicks,itemsPerClick,maxStack,clickIdleTimeoutTicks; private final double radius; private final boolean debug; private final JsonObject config;
 public CraftingDupe(JavaPlugin plugin,DupeCoordinator coordinator,JsonObject config,boolean debug){
  this.plugin=plugin;this.coordinator=coordinator;this.config=config;this.debug=debug;
  chance=JsonFiles.integer(config,"chance",100,0,100);minClicks=JsonFiles.integer(config,"min_clicks",3,1,100);
  maxClicks=Math.max(minClicks,JsonFiles.integer(config,"max_clicks",5,1,100));itemsPerClick=JsonFiles.integer(config,"extra_items_per_click",1,1,99);
  maxStack=JsonFiles.integer(config,"max_result_stack",99,1,99);clickIdleTimeoutTicks=JsonFiles.integer(config,"click_idle_timeout_ticks",20,1,100);
  radius=JsonFiles.decimal(config,"dropped_item_range",4.0,1.0,16.0);
 }
 @EventHandler public void onDrop(PlayerDropItemEvent event){
  UUID id=event.getPlayer().getUniqueId();Item dropped=event.getItemDrop();
  dropped.setPickupDelay(Math.max(dropped.getPickupDelay(),clickIdleTimeoutTicks+5));
  Session session=new Session(dropped.getUniqueId(),System.currentTimeMillis()+15_000L,0,0L);sessions.put(id,session);
  debug("Started session for "+event.getPlayer().getName()+"; item="+dropped.getItemStack().getType()+".");
  plugin.getServer().getScheduler().runTaskLater(plugin,()->{Session current=sessions.get(id);if(current!=null&&current.itemId().equals(session.itemId())){sessions.remove(id);debug("Session expired after "+current.clicks()+" qualifying clicks.");}},300L);
 }
 @EventHandler public void onQuit(PlayerQuitEvent event){sessions.remove(event.getPlayer().getUniqueId());}
 @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void onCraftClick(InventoryClickEvent event){
  if(!(event.getWhoClicked() instanceof Player player))return;
  InventoryType type=event.getView().getTopInventory().getType();if(type!=InventoryType.CRAFTING&&type!=InventoryType.WORKBENCH)return;
  if(event.getRawSlot()!=0)return;
  UUID id=player.getUniqueId();Session session=sessions.get(id);if(session==null)return;
  ItemStack result=event.getCurrentItem();if(result==null||result.getType().isAir()){debug("Ignored output click: output slot empty.");return;}
  if(System.currentTimeMillis()>session.expiresAt()){sessions.remove(id);debug("Ignored output click: session expired.");return;}
  Item entity=findTrackedItem(session.itemId());if(entity==null||!entity.isValid()){sessions.remove(id);debug("Ignored output click: dropped source item no longer exists.");return;}
  if(!entity.getWorld().equals(player.getWorld())||entity.getLocation().distanceSquared(player.getLocation())>radius*radius){sessions.remove(id);debug("Ignored output click: dropped item outside "+radius+" block range.");return;}
  if(result.getType()!=entity.getItemStack().getType()){debug("Ignored output click: recipe result "+result.getType()+" differs from dropped item "+entity.getItemStack().getType()+".");return;}
  int clicks=Math.min(maxClicks,session.clicks()+1);long generation=session.generation()+1L;
  sessions.put(id,new Session(session.itemId(),session.expiresAt(),clicks,generation));
  debug("Counted output click "+clicks+"/"+maxClicks+" for "+player.getName()+" ("+result.getType()+").");
  plugin.getServer().getScheduler().runTaskLater(plugin,()->finalizeSession(id,generation),clickIdleTimeoutTicks);
 }
 private void finalizeSession(UUID id,long generation){
  Session session=sessions.get(id);if(session==null||session.generation()!=generation)return;sessions.remove(id);
  if(System.currentTimeMillis()>session.expiresAt()){debug("Session expired before finalization.");return;}
  if(session.clicks()<minClicks){debug("Only "+session.clicks()+" qualifying clicks; "+minClicks+" required.");return;}
  Player player=plugin.getServer().getPlayer(id);if(player==null||!player.isOnline()){debug("Could not finish: player offline.");return;}
  Item entity=findTrackedItem(session.itemId());if(entity==null||!entity.isValid()){debug("Could not finish: tracked dropped item no longer exists.");return;}
  if(!entity.getWorld().equals(player.getWorld())||entity.getLocation().distanceSquared(player.getLocation())>radius*radius){debug("Could not finish: dropped item outside configured range.");return;}
  ItemStack dropped=entity.getItemStack();int requested=Math.min(maxStack-dropped.getAmount(),session.clicks()*itemsPerClick);
  if(requested<=0){debug("Stack cap "+maxStack+" reached; no extra items requested.");return;}
  int allowed=coordinator.authorize(player.getUniqueId(),player.getName(),"crafting",player.getWorld().getName(),config,dropped,requested,chance);
  if(allowed<=0){debug("Attempt rejected by blacklist, chance, or dupe limits for "+dropped.getType()+".");return;}
  ItemStack output=dropped.clone();output.setAmount(Math.min(maxStack,dropped.getAmount()+allowed));
  Map<Integer,ItemStack> overflow=player.getInventory().addItem(output);overflow.values().forEach(left->player.getWorld().dropItemNaturally(player.getLocation(),left));
  entity.remove();debug("Granted "+allowed+" extra "+dropped.getType()+" to "+player.getName()+" after "+session.clicks()+" clicks.");
 }
 private Item findTrackedItem(UUID id){for(var world:plugin.getServer().getWorlds()){var entity=world.getEntity(id);if(entity instanceof Item item)return item;}return null;}
 private void debug(String message){if(debug)plugin.getLogger().info("[Crafting Dupe] "+message);}
}
