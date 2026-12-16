package eu.uniche.tool.authoring.asset;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tells the frontend which kinds of asset the tool handles, so that its file choosers, its search
 * filter and its messages follow the same table the backend enforces.
 */
@RestController
public class AssetKindController {

	private final AssetKinds kinds;

	AssetKindController(AssetKinds kinds) {
		this.kinds = kinds;
	}

	@GetMapping("/api/v1/asset-kinds")
	List<AssetKinds.Kind> kinds() {
		return kinds.all();
	}

}
