package com.uti.fantasybaseball;

import com.uti.fantasybaseball.importing.RosterImportCommand;
import com.uti.fantasybaseball.importing.RosterSyncCommand;
import com.uti.fantasybaseball.statistics.MlbStatisticsCommand;
import com.uti.fantasybaseball.statistics.MlbPeriodCommand;
import com.uti.fantasybaseball.statistics.MlbSyncCommand;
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
		if (args.length > 0 && "import-mlb-stats".equals(args[0])) {
			MlbStatisticsCommand.run(args);
			return;
		}
		if (args.length > 0 && "import-mlb-periods".equals(args[0])) {
			MlbPeriodCommand.run(args);
			return;
		}
		if (args.length > 0 && "sync-mlb".equals(args[0])) {
			MlbSyncCommand.run(args);
			return;
		}
		SpringApplication.run(FantasybaseballApplication.class, args);
	}

}
