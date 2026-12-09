package com.uti.fantasybaseball;

import com.uti.fantasybaseball.importing.RosterImportCommand;
import com.uti.fantasybaseball.importing.RosterSyncCommand;
import java.io.IOException;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class FantasybaseballApplication {

	public static void main(String[] args) throws IOException {
		if (args.length > 0 && "import-rosters".equals(args[0])) {
			RosterImportCommand.run(args);
			return;
		}
		if (args.length > 0 && "sync-rosters".equals(args[0])) {
			RosterSyncCommand.run(args);
			return;
		}
		SpringApplication.run(FantasybaseballApplication.class, args);
	}

}
