package dev.evidence.probe;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
import dev.evidence.contract.ProbeContract.*;
@RestController
@RequestMapping("/internal")
public class ProbeController {
    private final ProbeService service;private final ObservationStore observations;
    public ProbeController(ProbeService s,ObservationStore o){service=s;observations=o;}
    @PostMapping("/tools/{name}") public Snapshot query(@PathVariable String name,@RequestBody Query q){return service.query(name,q);}
    @PostMapping("/observations") public Object append(@RequestBody ObservationStore.Batch batch){observations.append(batch);return Map.of("status","ACCEPTED");}
    @PostMapping("/recovery") public RecoveryReceipt recover(@RequestBody RecoveryCommand command){return service.recover(command);}
    @PostMapping("/products/{id}/index") public Object index(@PathVariable int id)throws Exception{return service.indexProduct(id);}
}
