-- phpMyAdmin SQL Dump
-- version 5.2.1
-- https://www.phpmyadmin.net/
--
-- Host: 127.0.0.1
-- Tempo de geração: 03/10/2026 às 05:01
-- Versão do servidor: 10.4.32-MariaDB
-- Versão do PHP: 8.0.30

SET SQL_MODE = "NO_AUTO_VALUE_ON_ZERO";
START TRANSACTION;
SET time_zone = "+00:00";


/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!40101 SET NAMES utf8mb4 */;

--
-- Banco de dados: `garagemdotiao`
--

-- --------------------------------------------------------

--
-- Estrutura para tabela `sessao_usuario`
--

CREATE TABLE IF NOT EXISTS `sessao_usuario` (
  `token` varchar(255) NOT NULL,
  `username` varchar(20) NOT NULL,
  `ip_address` varchar(45) NOT NULL,
  `created_at` timestamp NOT NULL DEFAULT current_timestamp()
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

-- --------------------------------------------------------

--
-- Estrutura para tabela `usuario`
--

CREATE TABLE IF NOT EXISTS `usuario` (
  `username` varchar(20) NOT NULL,
  `name` varchar(100) NOT NULL,
  `password` varchar(255) NOT NULL,
  `role` varchar(20) NOT NULL DEFAULT 'user',
  `created_at` timestamp NOT NULL DEFAULT current_timestamp(),
  `updated_at` timestamp NULL DEFAULT NULL ON UPDATE current_timestamp()
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

--
-- Conta inicial admin padrão (também garantida via código na inicialização do servidor)
--

INSERT IGNORE INTO `usuario` (`username`, `name`, `password`, `role`) VALUES
('admin', 'admin', 'Admin123!', 'admin');

-- --------------------------------------------------------

--
-- Estrutura para tabela `veiculo`
--

CREATE TABLE IF NOT EXISTS `veiculo` (
  `license_plate` varchar(7) NOT NULL,
  `brand` varchar(20) NOT NULL,
  `model` varchar(20) DEFAULT NULL,
  `type` enum('eletrico','combustao') NOT NULL,
  `username` varchar(20) NOT NULL,
  `created_at` timestamp NOT NULL DEFAULT current_timestamp(),
  `updated_at` timestamp NULL DEFAULT NULL ON UPDATE current_timestamp()
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

-- --------------------------------------------------------

--
-- Estrutura para tabela `vaga`
--

CREATE TABLE IF NOT EXISTS `vaga` (
  `spot_name` varchar(4) NOT NULL,
  `floor` int(11) NOT NULL,
  `type` enum('eletrico','combustao') NOT NULL,
  `status` enum('disponivel','fora_de_servico','ocupada') NOT NULL DEFAULT 'disponivel',
  `license_plate` varchar(7) DEFAULT NULL,
  `created_at` timestamp NOT NULL DEFAULT current_timestamp(),
  `updated_at` timestamp NULL DEFAULT NULL ON UPDATE current_timestamp()
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

-- --------------------------------------------------------

--
-- Estrutura para tabela `ticket` (EP-3)
-- Armazena o histórico imutável de entradas e saídas (sem FK em cascata para preservar histórico após renomear vaga ou excluir veículo/usuário)
--

CREATE TABLE IF NOT EXISTS `ticket` (
  `ticket_id` varchar(36) NOT NULL,
  `license_plate` varchar(7) NOT NULL,
  `spot_name` varchar(4) NOT NULL,
  `floor` int(11) NOT NULL,
  `type` enum('eletrico','combustao') NOT NULL,
  `entry_time` varchar(19) NOT NULL,
  `exit_time` varchar(19) DEFAULT NULL,
  `duration_minutes` int(11) DEFAULT NULL,
  `amount` decimal(10,2) DEFAULT NULL,
  `is_active` tinyint(1) NOT NULL DEFAULT 1,
  `created_at` timestamp NOT NULL DEFAULT current_timestamp(),
  `updated_at` timestamp NULL DEFAULT NULL ON UPDATE current_timestamp(),
  PRIMARY KEY (`ticket_id`),
  KEY `idx_ticket_license_plate_active` (`license_plate`, `is_active`),
  KEY `idx_ticket_spot_active` (`spot_name`, `is_active`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

--
-- Índices para tabelas despejadas
--

--
-- Índices de tabela `sessao_usuario`
--
ALTER TABLE `sessao_usuario`
  ADD PRIMARY KEY (`token`),
  ADD KEY `fk_username_session` (`username`);

--
-- Índices de tabela `usuario`
--
ALTER TABLE `usuario`
  ADD PRIMARY KEY (`username`);

--
-- Índices de tabela `veiculo`
--
ALTER TABLE `veiculo`
  ADD PRIMARY KEY (`license_plate`),
  ADD KEY `fk_username_veiculo` (`username`);

--
-- Índices de tabela `vaga`
--
ALTER TABLE `vaga`
  ADD PRIMARY KEY (`spot_name`),
  ADD UNIQUE KEY `uq_vaga_license_plate` (`license_plate`);

--
-- Restrições para tabelas despejadas
--

--
-- Restrições para tabelas `sessao_usuario`
--
ALTER TABLE `sessao_usuario`
  ADD CONSTRAINT `fk_username_session` FOREIGN KEY (`username`) REFERENCES `usuario` (`username`) ON DELETE CASCADE ON UPDATE CASCADE;

--
-- Restrições para tabelas `veiculo`
--
ALTER TABLE `veiculo`
  ADD CONSTRAINT `fk_username_veiculo` FOREIGN KEY (`username`) REFERENCES `usuario` (`username`) ON DELETE CASCADE ON UPDATE CASCADE;

--
-- Restrições para tabelas `vaga`
--
ALTER TABLE `vaga`
  ADD CONSTRAINT `fk_license_plate_vaga` FOREIGN KEY (`license_plate`) REFERENCES `veiculo` (`license_plate`) ON DELETE RESTRICT ON UPDATE CASCADE;
COMMIT;

/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
