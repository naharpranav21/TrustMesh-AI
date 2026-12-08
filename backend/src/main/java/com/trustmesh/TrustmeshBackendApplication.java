package com.trustmesh;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.nio.file.Path;

@SpringBootApplication
public class TrustmeshBackendApplication {

	public static void main(String[] args) {
		if (System.getProperty("trustmesh.db.dir") == null) {
			Path cwd = Path.of("").toAbsolutePath().normalize();
			String dbDir = cwd.endsWith("backend") ? "../database" : "./database";
			System.setProperty("trustmesh.db.dir", dbDir);
		}
		SpringApplication.run(TrustmeshBackendApplication.class, args);
	}

}
